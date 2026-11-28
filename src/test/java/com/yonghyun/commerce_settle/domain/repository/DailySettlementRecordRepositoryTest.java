package com.yonghyun.commerce_settle.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.yonghyun.commerce_settle.config.TimeConfig;
import com.yonghyun.commerce_settle.domain.entity.DailySettlementRecord;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.domain.settlement.TaxTypeSettlement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

@DataJpaTest
class DailySettlementRecordRepositoryTest {

	@Autowired
	private DailySettlementRecordRepository dailySettlementRecordRepository;

	@Test
	@DisplayName("같은 정산 기준일과 과세 구분 조합을 중복 저장하면 유니크 제약 위반 예외가 발생한다")
	void duplicateSettlementDateAndTaxTypeViolatesUniqueConstraint() {
		LocalDate targetDate = LocalDate.of(2026, 11, 28);
		LocalDateTime aggregatedAt = LocalDateTime.of(2026, 11, 29, 0, 10, 0);
		DailySettlement settlement = DailySettlement.of(
			targetDate,
			TimeConfig.SETTLEMENT_ZONE,
			1L,
			0L,
			TaxTypeSettlement.of(TaxType.TAXABLE, 1L, 0L, 11_000L, 0L, 10_000L, 1_000L),
			TaxTypeSettlement.of(TaxType.TAX_FREE, 0L, 0L, 0L, 0L, 0L, 0L)
		);

		dailySettlementRecordRepository.saveAndFlush(
			DailySettlementRecord.from(settlement, settlement.taxable(), aggregatedAt)
		);

		DailySettlementRecord duplicate = DailySettlementRecord.from(settlement, settlement.taxable(), aggregatedAt);

		assertThatThrownBy(() -> dailySettlementRecordRepository.saveAndFlush(duplicate))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	@DisplayName("같은 정산 기준일의 TAXABLE·TAX_FREE 두 행은 정상 저장되고 날짜별로 조회할 수 있다")
	void savesTaxableAndTaxFreeForSameDate() {
		LocalDate targetDate = LocalDate.of(2026, 11, 28);
		LocalDateTime aggregatedAt = LocalDateTime.of(2026, 11, 29, 0, 10, 0);
		DailySettlement settlement = DailySettlement.of(
			targetDate,
			TimeConfig.SETTLEMENT_ZONE,
			2L,
			1L,
			TaxTypeSettlement.of(TaxType.TAXABLE, 2L, 1L, 22_000L, 11_000L, 10_000L, 1_000L),
			TaxTypeSettlement.of(TaxType.TAX_FREE, 1L, 0L, 30_000L, 0L, 30_000L, 0L)
		);

		dailySettlementRecordRepository.saveAndFlush(
			DailySettlementRecord.from(settlement, settlement.taxable(), aggregatedAt)
		);
		dailySettlementRecordRepository.saveAndFlush(
			DailySettlementRecord.from(settlement, settlement.taxFree(), aggregatedAt)
		);

		List<DailySettlementRecord> found =
			dailySettlementRecordRepository.findBySettlementDateOrderByTaxTypeAsc(targetDate);

		assertThat(found).hasSize(2);
		assertThat(found).extracting(DailySettlementRecord::getTaxType)
			.containsExactlyInAnyOrder(TaxType.TAXABLE, TaxType.TAX_FREE);
	}
}
