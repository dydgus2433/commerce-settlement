# 지금: 7단계 (README) — 완료
- [x] 포트폴리오 README (목적·정산 규칙 매핑·아키텍처·설계 판단·API·실행·스택·배포 링크·이후 과제)
- [ ] GitHub 프로필 저장소 고정(Pinned) — 사용자 작업

# 보류
- [ ] 실제 AWS 배포 — 사용자 확인·계정·Secrets 준비 후에만 진행

# 완료
- [x] 7단계: README 정리 (문서 전용, PR `docs/stage7-readme`)
- [x] 6단계: GitHub Actions CI + Docker + `docs/DEPLOY_AWS.md` + `deploy.yml` (실배포 제외) (11/29, PR #6)
- [x] 5단계: Redis 캐시 (일 정산 조회 Spring Cache + Redis JSON 직렬화, `settlement:daily:{date}` 키 규칙, TTL 24h 외부화, `AFTER_COMMIT` 무효화, 오늘·미래/미집계 404 캐시 제외, `GracefulCacheErrorHandler` DB 폴백, 기본 `simple`/`redis` 프로필 분리, `docker-compose.yml` Redis 연동, CI Redis 실연동 테스트) (11/29, PR #7)
- [x] 4단계: 일 배치 매출 집계 (Spring Batch·스케줄·영속화·조회/재실행 API) (11/29, PR #5)
- [x] 3단계: 정산 규칙 구현·테스트 및 주문 단위 부가세 스냅샷 리팩터링 (11/28~11/29, PR #3·#4)
- [x] 2단계: 주문 상태 변화(결제완료 → 배송중 → 배송완료, 취소), 상태 변경 API, 테스트 (11/28, PR #2)
- [x] 1단계: 상품·주문 엔티티, 주문 생성·조회 API, 테스트 (11/28, PR #1)
- [x] 프로젝트 초기 설정, GitHub 업로드 (11/12)
