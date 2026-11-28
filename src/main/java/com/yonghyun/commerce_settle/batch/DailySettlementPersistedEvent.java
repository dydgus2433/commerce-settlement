package com.yonghyun.commerce_settle.batch;

import java.time.LocalDate;

/**
 * 일 정산 집계 결과가 {@code daily_settlement_records}에 저장(upsert)되었음을 알리는 내부 이벤트.
 *
 * <p>트랜잭션 커밋 이후({@code AFTER_COMMIT}) 해당 날짜의 캐시를 무효화하기 위해 발행된다.
 */
public record DailySettlementPersistedEvent(LocalDate settlementDate) {
}
