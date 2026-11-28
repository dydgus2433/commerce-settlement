package com.yonghyun.commerce_settle.service;

import com.yonghyun.commerce_settle.config.CacheConfig;
import com.yonghyun.commerce_settle.config.TimeConfig;
import com.yonghyun.commerce_settle.domain.entity.DailySettlementRecord;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.repository.DailySettlementRecordRepository;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.dto.DailySettlementResponse;
import com.yonghyun.commerce_settle.exception.ResourceNotFoundException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 일 배치로 영속화된 정산 결과({@code daily_settlement_records})를 조회하는 읽기 전용 서비스.
 *
 * <p>조회 API({@code GET /api/settlements/daily})는 매 요청마다 주문 테이블을 풀 스캔하지 않고
 * 이미 집계 완료된 정산 결과 테이블을 읽어 반환한다. 배치가 아직 실행되지 않았거나 실패해
 * 집계 결과가 없는 날짜는 {@link ResourceNotFoundException}(404 Not Found)을 던져
 * "실제 매출 0원(집계 완료)"과 "미집계"를 명확히 구분한다.
 *
 * <p>마감된 과거 날짜({@code settlementDate < today(Asia/Seoul)})만 {@code settlement:daily:{date}}
 * 키로 캐시하며, 오늘·미래 날짜와 미집계(404 예외) 응답은 캐시하지 않는다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DailySettlementQueryService {

	private final DailySettlementRecordRepository dailySettlementRecordRepository;
	private final Clock clock;

	/**
	 * 마감된 과거 날짜({@code settlementDate < today(Asia/Seoul)})인지 판별한다.
	 * 오늘 및 미래 날짜는 아직 매출·환불이 확정되지 않았으므로 캐시 대상에서 제외한다.
	 */
	public boolean isCacheableDate(LocalDate settlementDate) {
		return settlementDate != null && settlementDate.isBefore(LocalDate.now(clock));
	}

	@Cacheable(
		cacheNames = CacheConfig.DAILY_SETTLEMENT_CACHE,
		key = "#settlementDate.toString()",
		condition = "#root.target.isCacheableDate(#settlementDate)",
		unless = "#result == null"
	)
	public DailySettlementResponse getDailySettlement(LocalDate settlementDate) {
		Objects.requireNonNull(settlementDate, "정산 기준일은 필수입니다.");

		List<DailySettlementRecord> records =
			dailySettlementRecordRepository.findBySettlementDateOrderByTaxTypeAsc(settlementDate);

		Map<TaxType, DailySettlementRecord> byTaxType = new EnumMap<>(TaxType.class);
		for (DailySettlementRecord record : records) {
			byTaxType.put(record.getTaxType(), record);
		}

		DailySettlementRecord taxableRecord = byTaxType.get(TaxType.TAXABLE);
		DailySettlementRecord taxFreeRecord = byTaxType.get(TaxType.TAX_FREE);
		if (taxableRecord == null || taxFreeRecord == null) {
			throw new ResourceNotFoundException("해당 날짜의 일 정산 집계 결과가 존재하지 않습니다: " + settlementDate);
		}

		LocalDateTime aggregatedAt = taxableRecord.getAggregatedAt().isAfter(taxFreeRecord.getAggregatedAt())
			? taxableRecord.getAggregatedAt()
			: taxFreeRecord.getAggregatedAt();

		DailySettlement dailySettlement = DailySettlement.of(
			settlementDate,
			TimeConfig.SETTLEMENT_ZONE,
			taxableRecord.getTotalRecognizedOrderCount(),
			taxableRecord.getTotalRefundedOrderCount(),
			taxableRecord.toTaxTypeSettlement(),
			taxFreeRecord.toTaxTypeSettlement()
		);

		return DailySettlementResponse.from(dailySettlement, aggregatedAt);
	}
}
