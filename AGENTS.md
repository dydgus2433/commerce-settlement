# AGENTS.md — commerce-settlement

> **한 줄 소개**: 주문·결제·정산 미니 시스템(포트폴리오) — 커머스 실무에서 배운 정산 규칙을 코드와 테스트로 보여주는 프로젝트.
> **기술 스택**: Java 21, Spring Boot 4.1.2, Spring Data JPA, Spring Batch 6(JDBC), Spring Cache + Redis 7, H2(개발), JUnit 5, Gradle

## 1. 핵심 정산 규칙
- 매출은 결제일이 아니라 배송완료일(`deliveredAt`) 기준으로 인식한다.
- 취소·환불은 취소일 기준으로 매출에서 차감한다 (배송 전 취소 `CANCELED`는 정산 0원, 배송 후 환불 `REFUNDED`는 `refundedAt` 기준 차감).
- 면세(`TAX_FREE`)·과세(`TAXABLE`)를 구분해 집계한다.
- 일 단위 배치로 매출을 집계한다 (매일 00:10 `Asia/Seoul`, 전일 D-1).

## 2. 폴더 구조
- `src/main/java/com/yonghyun/commerce_settle/`
  - `controller/` — REST API (`ProductController`, `OrderController`, `SettlementController`)
  - `service/` — 주문·상품 서비스, 정산 집계(`DailySettlementService`), 배치 실행(`DailySettlementBatchService`), 캐시 조회/무효화(`DailySettlementQueryService`, `DailySettlementCacheEvictor`)
  - `batch/` — Spring Batch Job/Step/Tasklet/Scheduler, 멱등 upsert(`DailySettlementStore`), `AFTER_COMMIT` 캐시 무효화 리스너
  - `domain/entity/` — JPA 엔티티(`Product`, `Order`, `OrderItem`, `DailySettlementRecord`), 상태 enum(`OrderStatus`, `TaxType`), 상태 전이 예외
  - `domain/repository/` — Spring Data JPA 리포지토리 (`OrderRepository`, `ProductRepository`, `DailySettlementRecordRepository`)
  - `domain/settlement/` — 순수 정산 계산기(`DailySettlementCalculator`, `VatCalculator`) 및 결과 값 객체(`DailySettlement`, `TaxTypeSettlement`)
  - `dto/` — 요청/응답 Java `record` DTO (`ErrorResponse` 포함)
  - `config/` — `TimeConfig`(`Clock` Asia/Seoul), `CacheConfig`, `RedisCacheConfig`, `GracefulCacheErrorHandler`, `SchedulingConfig`, `SettlementCacheProperties`
  - `exception/` — `GlobalExceptionHandler`(`@RestControllerAdvice`), 커스텀 예외(`ResourceNotFoundException`, `SettlementBatchExecutionException`)
- `src/main/resources/` — `application.properties`(기본 H2 + `simple` 캐시), `application-redis.properties`(`redis` 프로필)
- `src/test/java/com/yonghyun/commerce_settle/` — 도메인·리포지토리·서비스·배치·캐시·API·Redis 실연동 테스트
- `docs/` — AWS 배포 준비 문서(`DEPLOY_AWS.md`), 루트 `PLAN.md`·`TODO.md`·`README.md`

## 3. 실행·빌드·타입검사·테스트 명령
```bash
# 전체 테스트 (기본 simple 캐시, Redis 실연동 테스트는 자동 skip)
./gradlew test                      # Windows: .\gradlew.bat test

# 컴파일 / 타입 검사
./gradlew compileJava compileTestJava

# 전체 빌드 (테스트 + JAR) / 실행 JAR만 빌드
./gradlew build
./gradlew bootJar -x test

# 로컬 실행 (H2 인메모리, Redis 불필요, 포트 8080, 콘솔 /h2-console)
./gradlew bootRun                   # Windows: .\gradlew.bat bootRun

# Docker Compose 실행 (앱 + Redis 7, SPRING_PROFILES_ACTIVE=redis)
docker compose up --build

# 실제 Redis 연동 테스트 포함 (로컬 Redis 6379 기동 필요, CI에서 자동 실행)
REDIS_INTEGRATION_TEST=true ./gradlew test
```
- `build.gradle`의 `test` 태스크는 `settlement.batch.schedule.enabled=false`를 자동 주입한다.

## 4. 테스트 작성 규칙
- 새 기능에는 항상 테스트 코드를 함께 작성한다.
- **외부 접속 금지**: 기본 `./gradlew test`는 H2 인메모리 DB + `spring.cache.type=simple`(`ConcurrentMapCacheManager`)로 외부 DB·Redis·네트워크 없이 통과해야 한다.
- **Redis 실연동 격리**: 실제 Redis가 필요한 테스트는 `@ActiveProfiles("redis")`와 `@EnabledIfEnvironmentVariable(named = "REDIS_INTEGRATION_TEST", matches = "true")`로 격리한다 (`DailySettlementRedisIntegrationTest`).
- **목/스파이·상태 격리**: 장애 시뮬레이션과 DB 호출 검증은 `@MockitoBean` / `@MockitoSpyBean`(`org.springframework.test.context.bean.override.mockito.*`)과 Mockito `mock()`을 사용한다. `@BeforeEach`/`@AfterEach`에서 `reset(...)`, 캐시 `clear()`, 리포지토리 `deleteAll()`, 배치 테스트의 `jobRepositoryTestUtils.removeJobExecutions()`로 상태를 초기화한다.
- **고정 시각**: 자정 경계·과거/오늘/미래 판별 테스트는 `Clock.fixed(..., TimeConfig.SETTLEMENT_ZONE)` 또는 `@TestConfiguration`의 `@Primary Clock`을 주입한다.
- **Spring Boot 4 테스트 패키지**: `@AutoConfigureMockMvc`는 `org.springframework.boot.webmvc.test.autoconfigure.*`, `@DataJpaTest`는 `org.springframework.boot.data.jpa.test.autoconfigure.*`, 배치 테스트는 `@SpringBatchTest` + `JobOperatorTestUtils`를 사용한다.

## 5. 코드 규칙
- **로깅**: Lombok `@Slf4j`를 사용하고 `key=value` 구조화 포맷(`targetDate={}, executionId={}, ...`)으로 기록한다. 예외 스택은 마지막 인자로 넘기며, 배치 수명주기(`DailySettlementJobExecutionListener`)와 캐시 장애 폴백(`GracefulCacheErrorHandler` warn) 등 핵심 경계에 남긴다.
- **설정·프로퍼티 추가**: 기본값은 `application.properties`, Redis 전용은 `application-redis.properties`에 추가한다. 묶음 프로퍼티는 `@ConfigurationProperties` Java `record` + `@DefaultValue` + 컴팩트 생성자 유효성 검증(`SettlementCacheProperties`)으로 정의하고 `@EnableConfigurationProperties`로 등록한다.
- **계층·트랜잭션**: Controller는 얇게 유지하며 `@Valid`와 `ResponseEntity`를 사용한다. DTO는 Java `record` + 정적 팩터리(`from`/`of`)로 작성한다. Service는 클래스 레벨 `@Transactional(readOnly = true)`을 기본으로 두고 쓰기 메서드에만 `@Transactional`을 붙인다. `spring.jpa.open-in-view=false`이므로 연관 컬렉션 조회는 `join fetch`(`findAllWithItems`, `findByIdWithItems`)를 사용한다.
- **도메인·예외**: 금액은 원 단위 `long`과 `Math.addExact`/`subtractExact`/`multiplyExact`를 사용한다. 상태 전이 검증은 `OrderStatus`·`Order` 도메인 메서드에 집중한다. API 예외는 `GlobalExceptionHandler`에서 `ErrorResponse`로 매핑한다(`IllegalArgumentException`/`ArithmeticException`/유효성 → 400, `ResourceNotFoundException` → 404, `IllegalOrderStatusTransitionException` → 409, `SettlementBatchExecutionException` → 500).

## 6. 함정 (코드 근거)
- **Spring Boot 4.1 + Spring Batch 6 + Jackson 3**:
  - `spring-boot-starter-batch-jdbc`가 JDBC `JobRepository`·`JobOperator`를 자동 구성하므로 `@EnableBatchProcessing`을 붙이지 않는다 (`DailySettlementJobConfig`).
  - Batch 6은 패키지 경로가 `org.springframework.batch.core.job.*`·`org.springframework.batch.core.step.*`·`org.springframework.batch.infrastructure.repeat.RepeatStatus`이며, `JobLauncher` 대신 `JobOperator.start(...)`를 사용한다.
  - Jackson 3는 `tools.jackson.databind.json.JsonMapper`를 사용한다(`com.fasterxml.jackson` 아님, `RedisCacheConfig`).
- **주문 단위 VAT 스냅샷 (1원 오차 방지)**:
  - 부동소수점(`double`/`float`)과 일 합계 1/11 재계산을 금지한다(과세 10원×6건 시 일 합계 55/5 vs 주문 합 54/6 차이 및 교차일 환불 누계 불일치).
  - `Order` 생성 시 4개 불변 스냅샷(`taxableAmount`, `taxableSupplyAmount`, `taxableVatAmount`, `taxFreeAmount`)을 저장하고, `DailySettlementCalculator`는 스냅샷 합(+배송완료 / -환불 역분개)만 사용한다. `OrderItem`도 상품명·단가·과세구분을 스냅샷 복사한다.
- **시간대·자정 경계**:
  - `LocalDateTime.now()` 직접 호출 금지. 반드시 주입된 `Clock`(`TimeConfig.SETTLEMENT_ZONE = Asia/Seoul`)을 사용한다.
  - 일 정산 범위는 반열린 구간 `[D 00:00:00, D+1 00:00:00)`(`>= startInclusive and < endExclusive`)이다.
- **배치 멱등성·원자성·조회 경계**:
  - 동일 `targetDate` 재실행 시 `JobInstanceAlreadyCompleteException`을 피하기 위해 고유 `runId`(UUID)를 식별 파라미터로 함께 전달한다 (`DailySettlementBatchService`).
  - `daily_settlement_records`는 `(settlement_date, tax_type)` 유니크 제약과 Step 단일 트랜잭션 upsert로 과세·면세 2행 부분 커밋을 막는다.
  - `GET /api/settlements/daily`는 주문 테이블을 스캔하지 않고 `daily_settlement_records`만 조회한다(미집계 404 vs 0원 집계 200 구분). `POST /api/settlements/daily/{date}/rerun`은 오늘·미래 날짜를 400으로 거절한다.
- **Redis 캐시 정합성·장애 폴백**:
  - 키는 단일 콜론 `settlement:daily:{YYYY-MM-DD}`(`computePrefixWith(cacheName -> cacheName + ":")`), null 캐싱 금지, 마감된 과거일(`date < today(Asia/Seoul)`)만 캐시하고 오늘·미래·미집계 404는 제외한다.
  - 캐시 무효화는 `DailySettlementPersistedEvent` + `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`으로 커밋 후 수행해 롤백 시 기존 캐시를 보호하고 커밋 전 stale 적재를 막는다.
  - `GracefulCacheErrorHandler`가 캐시 `get`/`put`/`evict`/`clear` 예외를 흡수해 DB 폴백하므로 Redis 장애가 조회·배치 실패로 전파되지 않는다.

## 7. 작업·협업·배포 규칙
- 정산 규칙 구현과 테스트도 AI(봇)가 작성한다(2026-11-28 변경). 사용자는 완성 후 설계와 규칙을 설명할 수 있게 파악한다.
- 코드를 바꾸면 무엇을 왜 바꿨는지 짧게 설명한다.
- 비밀값(API 키, 비밀번호)은 절대 커밋하지 않는다.
- 진행 상황은 `TODO.md`, 전체 계획은 `PLAN.md`를 따른다.
- **역할 분업**: 배포·머지는 사람(Claude)이 담당하고, 봇은 브랜치 생성·작업·PR 생성 및 보고까지만 수행한다(`main` 직접 push, 임의 머지, 실배포 금지).
- AWS 실배포(`.github/workflows/deploy.yml`, `docs/DEPLOY_AWS.md`)는 사용자 확인·계정·Secrets 준비 후에만 수동 진행한다.
