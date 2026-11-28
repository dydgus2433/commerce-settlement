# 지금: 6단계 (GitHub Actions CI + AWS 배포 준비)
- [x] CI 워크플로 (`.github/workflows/ci.yml`: JDK 21 Temurin, `./gradlew test`, Gradle cache, 실패 시 테스트 리포트 artifact, Redis service 주석 준비)
- [x] `gradlew` Linux 실행 비트 (`100755`)
- [x] multi-stage `Dockerfile` (JDK build → JRE 21 non-root) + `.dockerignore` + `docker-compose.yml`
- [x] `docs/DEPLOY_AWS.md` (EC2+Compose 권장, Fargate/App Runner 비교, Secrets 이름만, 공식 단가 기반 추정)
- [x] `deploy.yml` (workflow_dispatch only, Secrets 없으면 조기 종료, 기본 무배포)
- [ ] 실제 AWS 배포 — 사용자 확인·계정·Secrets 준비 후에만 진행

# 완료
- [x] 5단계: Redis 캐시 (일 정산 조회 Spring Cache + Redis JSON 직렬화, `settlement:daily:{date}` 키 규칙, TTL 24h 외부화, `AFTER_COMMIT` 무효화, 오늘·미래/미집계 404 캐시 제외, `GracefulCacheErrorHandler` DB 폴백, 기본 `simple`/`redis` 프로필 분리, `docker-compose.yml` Redis 연동, CI Redis 실연동 테스트) (11/29)
- [x] 4단계: 일 배치 매출 집계 (Spring Batch·스케줄·영속화·조회/재실행 API) (11/29, PR #5)
- [x] 3단계: 정산 규칙 구현·테스트 및 주문 단위 부가세 스냅샷 리팩터링 (11/28~11/29, PR #3)
- [x] 2단계: 주문 상태 변화(결제완료 → 배송중 → 배송완료, 취소), 상태 변경 API, 테스트 (11/28, PR #2)
- [x] 1단계: 상품·주문 엔티티, 주문 생성·조회 API, 테스트 (11/28, PR #1)
- [x] 프로젝트 초기 설정, GitHub 업로드 (11/12)
