# commerce-settlement

[![CI](https://github.com/dydgus2433/commerce-settlement/actions/workflows/ci.yml/badge.svg)](https://github.com/dydgus2433/commerce-settlement/actions/workflows/ci.yml)

커머스 실무의 **정산 규칙**(배송완료일 매출 인식 · 환불일 차감 · 과세/면세 · 일 배치)을 Spring Boot 코드와 테스트로 보여주는 포트폴리오 미니 시스템입니다.

## 목차

1. [왜 만들었나](#1-왜-만들었나)
2. [정산 규칙 → 코드 → 테스트](#2-정산-규칙--코드--테스트)
3. [아키텍처](#3-아키텍처)
4. [핵심 설계 판단](#4-핵심-설계-판단)
5. [API 요약](#5-api-요약)
6. [실행 방법](#6-실행-방법)
7. [기술 스택](#7-기술-스택)
8. [배포](#8-배포)
9. [이후 과제](#9-이후-과제)

---

## 1. 왜 만들었나

커머스에서 배운 정산 규칙을 **설명만이 아니라 코드·테스트로 증명**하기 위해 만들었습니다 (`CLAUDE.md`).

- 결제일 ≠ 매출일, 취소/환불 타이밍에 따라 집계가 갈리는 이유를 도메인에 고정
- 부가세 1원 오차·멱등 재집계·캐시 무효화처럼 면접에서 자주 묻는 trade-off를 실제 구현으로 남김
- 1~6단계는 기능·CI까지 머지 완료, 이 README는 7단계(문서)입니다

---

## 2. 정산 규칙 → 코드 → 테스트

| 정산 규칙 | 구현 | 대표 테스트 |
| --- | --- | --- |
| 매출은 **배송완료일**(`deliveredAt`) 기준 인식 (결제일 아님) | `DailySettlementCalculator`, `OrderRepository.findDeliveredOrdersBetween` | `DailySettlementCalculatorTest.revenueIsRecognizedOnDeliveryDateNotPaymentDate` |
| **배송 전 취소**(`CANCELED`)는 정산 0원 | `PAID/SHIPPING → CANCELED`, `deliveredAt == null` | `preDeliveryCancellationDoesNotAffectSettlement` |
| **배송 후 환불**(`REFUNDED`)은 환불일(`refundedAt`) 기준 차감 | `Order.refund`, `findRefundedOrdersBetween` | `refundAfterDeliveryRecognizesOnDeliveryDateAndDeductsOnRefundDate` |
| **과세 / 면세** 구분 집계 | `OrderItem.taxType` 스냅샷, `TaxTypeSettlement` | `mixedTaxOrderSplitsTaxableAndTaxFreeAccurately` |
| 부가세는 **주문 단위** 1/11 `HALF_UP` 스냅샷 합 (일 합계 1회 아님) | `VatCalculator`, `Order` VAT 스냅샷 4컬럼, 일 정산은 스냅샷 합·환불 역분개 | PR #4 예시 표 · `DailySettlementCalculatorTest` (10원×6건) |
| **일 단위 배치**로 집계·영속화 | Spring Batch Job/Step → `daily_settlement_records`, 매일 00:10 KST | `DailySettlementJobTest`, 스케줄러·rerun API 테스트 |
| 기준일 시간대 **Asia/Seoul**, 반열린 자정 구간 `[D, D+1)` | `TimeConfig.SETTLEMENT_ZONE`, `Clock` | `midnightBoundaryInAsiaSeoulIsHalfOpenInterval` |

### 주문 단위 VAT vs 일 합계 1원 차이 (PR #4)

과세 **10원** 주문 6건을 같은 날 배송완료한 경우:

| 방식 | 과세 순매출 | 공급가액 | 부가세 |
| --- | ---: | ---: | ---: |
| 일 합계에 1/11 1회 | 60 | 55 | 5 |
| **주문 단위 합 (채택)** | 60 | **54** | **6** |

교차일 환불에서도 주문 스냅샷 역분개를 쓰면 누계 부가세가 남은 주문과 일치합니다. 그래서 주문 생성 시 `taxableAmount` / `taxableSupplyAmount` / `taxableVatAmount` / `taxFreeAmount`를 스냅샷하고, 일 정산은 그 합만 사용합니다.

---

## 3. 아키텍처

### 주문 상태

```mermaid
stateDiagram-v2
    [*] --> PAID: create order
    PAID --> SHIPPING: ship
    SHIPPING --> DELIVERED: deliver (매출 인식일)
    DELIVERED --> REFUNDED: refund (환불 차감일)
    PAID --> CANCELED: cancel (매출 미인식)
    SHIPPING --> CANCELED: cancel (매출 미인식)
    CANCELED --> [*]
    REFUNDED --> [*]
```

| From \\ To | PAID | SHIPPING | DELIVERED | CANCELED | REFUNDED |
| --- | --- | --- | --- | --- | --- |
| PAID | ✗ | ✓ | ✗ | ✓ | ✗ |
| SHIPPING | ✗ | ✗ | ✓ | ✓ | ✗ |
| DELIVERED | ✗ | ✗ | ✗ | ✗ | ✓ |
| CANCELED | ✗ | ✗ | ✗ | ✗ | ✗ |
| REFUNDED | ✗ | ✗ | ✗ | ✗ | ✗ |

불법 전이는 `IllegalOrderStatusTransitionException` → API **409**.

### 일 정산 배치 흐름

```mermaid
flowchart TD
    S["DailySettlementScheduler\n00:10 KST · D-1"] --> BS["DailySettlementBatchService\ntargetDate + runId UUID"]
    API["POST /api/settlements/daily/{date}/rerun"] --> BS
    BS -->|"JobOperator.start"| JOB["dailySettlementJob"]
    JOB <--> META[("BATCH_* 메타 테이블")]
    JOB --> STEP["aggregateDailySettlementStep\nTasklet · 단일 TX"]
    STEP --> SVC["DailySettlementService.aggregate"]
    STEP --> STORE["DailySettlementStore.upsert"]
    STORE --> DB[("daily_settlement_records\nUK date+tax_type")]
    STORE -->|"AFTER_COMMIT"| EVICT["CacheEvict settlement:daily:{date}"]
    GET["GET /api/settlements/daily?date="] --> QS["DailySettlementQueryService\n@Cacheable"]
    QS --> CACHE[("Redis / simple")]
    QS --> DB
```

### 캐시 (조회 · 무효화)

- **대상**: 마감된 과거일 일 정산 조회만 (`settlement:daily:{YYYY-MM-DD}`, TTL 24h)
- **제외**: 오늘·미래 날짜, 미집계 404 (잘못된 상태/404 고착 방지)
- **무효화**: 배치/rerun upsert **커밋 후**(`AFTER_COMMIT`)
- **장애**: `GracefulCacheErrorHandler` → DB 폴백, API는 계속 200/404

---

## 4. 핵심 설계 판단

**원 단위 `long` 금액**  
`double`/`float` 오차를 막고, `Math.multiplyExact`/`addExact`로 오버플로우까지 생성 시점에 검증합니다.

**주문상품 스냅샷 (`OrderItem`)**  
주문 시점의 상품명·단가·과세구분을 복사해, 이후 `Product` 변경이 과거 주문·정산을 흔들지 않게 합니다.

**상태 전이는 도메인/enum**  
허용 전이를 `OrderStatus` + `Order.ship/deliver/cancel/refund`에 모아 서비스 if 분산과 API 불일치를 줄입니다.

**`Clock` 주입**  
`LocalDateTime.now()` 대신 `Clock`(기본 `Asia/Seoul`)을 써서 배송/환불 시각·자정 경계를 고정 시각으로 테스트합니다.

**배송 전 취소 vs 배송 후 환불**  
`CANCELED`는 매출 미인식(0원). `REFUNDED`는 `deliveredAt`을 유지한 채 `refundedAt`으로 인식일(+)/환불일(-)을 분리합니다.

**주문 단위 VAT 스냅샷**  
일 합계 1/11은 1원 어긋남·교차일 환불 누계 불일치가 나므로, 주문 생성 시 부가세를 고정하고 일 정산은 스냅샷 합·역분개만 합니다.

**Spring Batch 멱등·재실행**  
`targetDate` + `runId`(UUID)로 JobInstance 충돌을 피하고, `(settlement_date, tax_type)` upsert로 결과 테이블도 재실행 안전합니다. Step 단일 트랜잭션으로 과세/면세 2행 부분 커밋을 막습니다.

**캐시 대상·무효화·Redis 폴백**  
변경이 드문 과거 일 정산만 캐시하고, 쓰기는 배치 한 경로라 무효화 경계가 명확합니다. Redis 장애 시에도 조회/재실행이 죽지 않도록 가용성 우선 폴백 + TTL 안전망을 택했습니다.

---

## 5. API 요약

| Method | Path | 설명 |
| --- | --- | --- |
| `POST` | `/api/products` | 상품 등록 |
| `GET` | `/api/products/{id}` | 상품 단건 조회 |
| `POST` | `/api/orders` | 주문 생성 (`PAID`) |
| `GET` | `/api/orders` | 주문 목록 |
| `GET` | `/api/orders/{id}` | 주문 단건 (상태·시각·VAT 스냅샷 포함) |
| `POST` | `/api/orders/{id}/ship` | `PAID → SHIPPING` |
| `POST` | `/api/orders/{id}/deliver` | `SHIPPING → DELIVERED` |
| `POST` | `/api/orders/{id}/cancel` | `PAID\|SHIPPING → CANCELED` |
| `POST` | `/api/orders/{id}/refund` | `DELIVERED → REFUNDED` |
| `GET` | `/api/settlements/daily?date=YYYY-MM-DD` | 일 정산 조회 (미집계 404) |
| `POST` | `/api/settlements/daily/{date}/rerun` | 해당일 배치 재실행 (오늘·미래 400) |

### curl 예시

```bash
# 상품
curl -X POST http://localhost:8080/api/products \
  -H "Content-Type: application/json" \
  -d '{"name":"무선 키보드","price":89000,"taxType":"TAXABLE"}'

# 주문 → 배송 → 배송완료
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{"items":[{"productId":1,"quantity":1}]}'
curl -X POST http://localhost:8080/api/orders/1/ship
curl -X POST http://localhost:8080/api/orders/1/deliver

# 일 정산 재실행·조회 (과거 날짜)
curl -X POST http://localhost:8080/api/settlements/daily/2026-11-28/rerun
curl "http://localhost:8080/api/settlements/daily?date=2026-11-28"
```

---

## 6. 실행 방법

### 로컬 (H2, Redis 불필요)

기본 프로필은 `spring.cache.type=simple`이라 Redis 없이 기동·테스트됩니다.

```bash
./gradlew bootRun
# Windows: .\gradlew.bat bootRun
```

- DB: H2 인메모리 (`jdbc:h2:mem:commerce`), 콘솔 `/h2-console`
- 포트: `8080`

### Docker Compose (앱 + Redis)

```bash
docker compose up --build
```

`SPRING_PROFILES_ACTIVE=redis`로 Redis 캐시가 켜집니다.

로컬 JAR만 Redis 프로필로 돌리려면:

```bash
docker run -d --name commerce-redis -p 6379:6379 redis:7-alpine
./gradlew bootRun --args="--spring.profiles.active=redis"
```

### 테스트

```bash
./gradlew test
# Windows: .\gradlew.bat test
```

- 로컬: Redis 실연동 테스트는 기본 skip (`REDIS_INTEGRATION_TEST` 미설정)
- CI: Redis 7 서비스 + `REDIS_INTEGRATION_TEST=true`로 실연동 포함

### CI

Push/PR 시 [`.github/workflows/ci.yml`](.github/workflows/ci.yml)이 JDK 21 Temurin으로 `./gradlew test`를 실행합니다.  
배포 워크플로(`deploy.yml`)는 `workflow_dispatch` 전용이며 Secrets/`confirm` 없으면 **실제 배포하지 않습니다**.

---

## 7. 기술 스택

| 구분 | 기술 |
| --- | --- |
| Language | Java 21 |
| Framework | Spring Boot 4.1.2 |
| Persistence | Spring Data JPA, H2 (개발/데모) |
| Batch | Spring Batch (JDBC JobRepository) |
| Cache | Spring Cache + Redis 7 (`redis` 프로필) |
| Test | JUnit 5, Spring Boot Test / Batch Test |
| CI | GitHub Actions |
| Container | Docker multi-stage, Docker Compose |

---

## 8. 배포

AWS 실배포는 **아직 하지 않았습니다**. 준비 문서만 있습니다.

→ [`docs/DEPLOY_AWS.md`](docs/DEPLOY_AWS.md) (EC2 + Compose 권장, Fargate/App Runner 비교, Secrets **이름만**, 비용은 공식 단가 기준 추정)

계정·Secrets·사용자 확인 후에만 수동 배포를 진행합니다.

---

## 9. 이후 과제

PR에서 “later / out of scope”로 남겨 둔 항목:

| 항목 | 출처 |
| --- | --- |
| **부분 반품/부분 환불** (수량·금액 단위) | PR #2·#3 — 현재는 주문 전액 환불(`REFUNDED`)만 |
| **정산 원장(`SettlementLedger`) 테이블** | PR #3 — 부분 환불·쿠폰/배송비 분담·사후 조정이 생기면 주문 단일 소스에서 확장 |
| **주문 상태 이력 테이블** | PR #2 — 전액 모델에서는 `canceledAt`/`refundedAt`으로 충분, 감사 추적이 필요해지면 추가 |
| **주문/상품 조회 캐시** | PR #7 — 현재 캐시는 일 정산 조회만 |
| **실제 AWS 배포** | PR #6 · `TODO.md` — 문서·워크플로만 준비, 계정 확인 후 |
| **GitHub 프로필 고정(Pinned)** | PLAN 7단계 잔여 |

---

규칙·단계별 진행: [`CLAUDE.md`](CLAUDE.md) · [`PLAN.md`](PLAN.md) · [`TODO.md`](TODO.md)
