# 지금: 4단계 (일 배치 매출 집계)
- [x] 일 정산 집계 결과 영속화 테이블(`daily_settlement_records`, `(settlement_date, tax_type)` 유니크 제약, upsert 재집계)
- [x] Spring Batch 일 정산 Job/Step (`DailySettlementService.aggregate` 재사용, 매일 00:10 KST `@Scheduled` 스케줄러)
- [x] 저장된 정산 결과 조회 API (`GET /api/settlements/daily`, 미집계 날짜 404) 및 수동 재실행 API (`POST /api/settlements/daily/{date}/rerun`)
- [x] 배치 실행·멱등성·자정 경계·트랜잭션 원자성·실패 복구·API 테스트

# 다음: 5단계 (Redis 캐시)
- [ ] 일 정산 조회 결과 Redis 캐싱 및 재집계 시 캐시 무효화

# 완료
- [x] 3단계: 정산 규칙 구현·테스트 및 주문 단위 부가세 스냅샷 리팩터링 (11/28~11/29, PR #3)
- [x] 2단계: 주문 상태 변화(결제완료 → 배송중 → 배송완료, 취소), 상태 변경 API, 테스트 (11/28, PR #2)
- [x] 1단계: 상품·주문 엔티티, 주문 생성·조회 API, 테스트 (11/28, PR #1)
- [x] 프로젝트 초기 설정, GitHub 업로드 (11/12)
