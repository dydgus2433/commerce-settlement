# 전체 계획

- [x] 0단계. 프로젝트 생성, GitHub 업로드 (11/12)
- [x] 1단계. 상품·주문 엔티티와 주문 생성 API (11/28, PR #1)
- [x] 2단계. 주문 상태 변화: 결제완료 → 배송중 → 배송완료 → 취소 (11/28, PR #2)
- [x] 3단계. 정산 규칙 구현과 테스트 (11/28, PR #3)
  - [x] 리팩터링: 주문 단위 부가세 계산 및 `Order` 스냅샷 저장(`taxableAmount`, `taxableSupplyAmount`, `taxableVatAmount`, `taxFreeAmount`), 일 정산은 주문 스냅샷 합(+배송완료 / -환불 역분개)으로 집계 (11/29, PR #4)
- [x] 4단계. 일 배치 매출 집계 (11/29, PR #5)
- [x] 5단계. Redis 캐시 (11/29, PR #7)
- [x] 6단계. GitHub Actions 테스트 자동화, AWS 배포 준비 (CI·Docker·문서; 실배포는 사용자 확인 후) (11/29, PR #6)
- [x] 7단계. README 정리 (11/29)
  - [ ] GitHub 프로필 고정 (사용자)
