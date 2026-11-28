package com.yonghyun.commerce_settle.domain.repository;

import com.yonghyun.commerce_settle.domain.entity.DailySettlementRecord;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DailySettlementRecordRepository extends JpaRepository<DailySettlementRecord, Long> {

	List<DailySettlementRecord> findBySettlementDateOrderByTaxTypeAsc(LocalDate settlementDate);

	Optional<DailySettlementRecord> findBySettlementDateAndTaxType(LocalDate settlementDate, TaxType taxType);
}
