package com.yonghyun.commerce_settle.batch;

import com.yonghyun.commerce_settle.domain.entity.DailySettlementRecord;
import com.yonghyun.commerce_settle.domain.repository.DailySettlementRecordRepository;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.domain.settlement.TaxTypeSettlement;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 일 정산 집계 결과를 {@code daily_settlement_records} 테이블에 멱등(upsert) 영속화하는 저장소 컴포넌트.
 *
 * <p>Spring Batch Step 트랜잭션 안에서 실행되어 과세({@code TAXABLE})·면세({@code TAX_FREE}) 두 행이
 * 원자적으로 커밋되거나 함께 롤백되도록 보장한다. 두 행 저장 후 {@link DailySettlementPersistedEvent}를
 * 발행해 트랜잭션 커밋 이후 해당 날짜의 조회 캐시가 무효화되도록 한다.
 */
@Component
@RequiredArgsConstructor
public class DailySettlementStore {

	private final DailySettlementRecordRepository dailySettlementRecordRepository;
	private final ApplicationEventPublisher eventPublisher;

	@Transactional(propagation = Propagation.REQUIRED)
	public void upsert(DailySettlement settlement, LocalDateTime aggregatedAt) {
		upsertTaxType(settlement, settlement.taxable(), aggregatedAt);
		upsertTaxType(settlement, settlement.taxFree(), aggregatedAt);
		eventPublisher.publishEvent(new DailySettlementPersistedEvent(settlement.settlementDate()));
	}

	private void upsertTaxType(
		DailySettlement settlement,
		TaxTypeSettlement taxTypeSettlement,
		LocalDateTime aggregatedAt
	) {
		DailySettlementRecord record = dailySettlementRecordRepository
			.findBySettlementDateAndTaxType(settlement.settlementDate(), taxTypeSettlement.taxType())
			.map(existing -> {
				existing.updateFrom(settlement, taxTypeSettlement, aggregatedAt);
				return existing;
			})
			.orElseGet(() -> DailySettlementRecord.from(settlement, taxTypeSettlement, aggregatedAt));

		dailySettlementRecordRepository.saveAndFlush(record);
	}
}
