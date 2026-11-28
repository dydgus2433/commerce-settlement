package com.yonghyun.commerce_settle.domain.entity;

import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.domain.settlement.TaxTypeSettlement;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 일 배치 매출 집계 결과 영속화 엔티티.
 *
 * <p>정산 기준일({@code settlementDate}) × 과세 구분({@code taxType}) 단위로 1행씩 저장되며,
 * {@code (settlement_date, tax_type)} 유니크 제약으로 동일 기준일 중복 행 생성을 방지한다.
 */
@Entity
@Table(
	name = "daily_settlement_records",
	uniqueConstraints = @UniqueConstraint(
		name = "uk_daily_settlement_date_tax_type",
		columnNames = {"settlement_date", "tax_type"}
	)
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DailySettlementRecord {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "settlement_date", nullable = false, updatable = false)
	private LocalDate settlementDate;

	@Enumerated(EnumType.STRING)
	@Column(name = "tax_type", nullable = false, updatable = false, length = 20)
	private TaxType taxType;

	/** 해당 과세 구분 품목이 포함된 배송완료 주문 건수 */
	@Column(nullable = false)
	private long salesCount;

	/** 해당 과세 구분 품목이 포함된 환불 주문 건수 */
	@Column(nullable = false)
	private long refundCount;

	/** 해당 기준일 전체 배송완료 주문 건수 (과세·면세 혼합 주문 중복 제거) */
	@Column(nullable = false)
	private long totalRecognizedOrderCount;

	/** 해당 기준일 전체 환불 주문 건수 (과세·면세 혼합 주문 중복 제거) */
	@Column(nullable = false)
	private long totalRefundedOrderCount;

	/** 배송완료 매출 인식액 (부가세 포함) */
	@Column(nullable = false)
	private long salesAmount;

	/** 환불 차감액 (부가세 포함) */
	@Column(nullable = false)
	private long refundAmount;

	/** 순매출액 ({@code salesAmount - refundAmount}) */
	@Column(nullable = false)
	private long netSalesAmount;

	/** 공급가액 (주문 단위 스냅샷 합) */
	@Column(nullable = false)
	private long supplyAmount;

	/** 부가세 (주문 단위 스냅샷 합, 면세는 항상 0) */
	@Column(nullable = false)
	private long vatAmount;

	/** 배치 집계 시각 ({@code Asia/Seoul} 기준) */
	@Column(nullable = false)
	private LocalDateTime aggregatedAt;

	private DailySettlementRecord(
		LocalDate settlementDate,
		TaxType taxType,
		long salesCount,
		long refundCount,
		long totalRecognizedOrderCount,
		long totalRefundedOrderCount,
		long salesAmount,
		long refundAmount,
		long netSalesAmount,
		long supplyAmount,
		long vatAmount,
		LocalDateTime aggregatedAt
	) {
		this.settlementDate = Objects.requireNonNull(settlementDate, "정산 기준일은 필수입니다.");
		this.taxType = Objects.requireNonNull(taxType, "과세 구분은 필수입니다.");
		applyValues(
			taxType,
			salesCount,
			refundCount,
			totalRecognizedOrderCount,
			totalRefundedOrderCount,
			salesAmount,
			refundAmount,
			netSalesAmount,
			supplyAmount,
			vatAmount,
			aggregatedAt
		);
	}

	public static DailySettlementRecord from(
		DailySettlement settlement,
		TaxTypeSettlement taxTypeSettlement,
		LocalDateTime aggregatedAt
	) {
		Objects.requireNonNull(settlement, "일 정산 집계 결과는 필수입니다.");
		Objects.requireNonNull(taxTypeSettlement, "과세 구분별 집계 결과는 필수입니다.");
		return new DailySettlementRecord(
			settlement.settlementDate(),
			taxTypeSettlement.taxType(),
			taxTypeSettlement.recognizedOrderCount(),
			taxTypeSettlement.refundedOrderCount(),
			settlement.recognizedOrderCount(),
			settlement.refundedOrderCount(),
			taxTypeSettlement.salesAmount(),
			taxTypeSettlement.refundAmount(),
			taxTypeSettlement.netSalesAmount(),
			taxTypeSettlement.supplyAmount(),
			taxTypeSettlement.vatAmount(),
			aggregatedAt
		);
	}

	/**
	 * 동일 {@code (settlementDate, taxType)} 레코드를 재집계 결과로 멱등 갱신한다.
	 */
	public void updateFrom(
		DailySettlement settlement,
		TaxTypeSettlement taxTypeSettlement,
		LocalDateTime aggregatedAt
	) {
		Objects.requireNonNull(settlement, "일 정산 집계 결과는 필수입니다.");
		Objects.requireNonNull(taxTypeSettlement, "과세 구분별 집계 결과는 필수입니다.");
		if (!this.settlementDate.equals(settlement.settlementDate())) {
			throw new IllegalArgumentException(
				"정산 기준일이 일치하지 않습니다. 기존=" + this.settlementDate + ", 요청=" + settlement.settlementDate()
			);
		}
		if (this.taxType != taxTypeSettlement.taxType()) {
			throw new IllegalArgumentException(
				"과세 구분이 일치하지 않습니다. 기존=" + this.taxType + ", 요청=" + taxTypeSettlement.taxType()
			);
		}
		applyValues(
			taxTypeSettlement.taxType(),
			taxTypeSettlement.recognizedOrderCount(),
			taxTypeSettlement.refundedOrderCount(),
			settlement.recognizedOrderCount(),
			settlement.refundedOrderCount(),
			taxTypeSettlement.salesAmount(),
			taxTypeSettlement.refundAmount(),
			taxTypeSettlement.netSalesAmount(),
			taxTypeSettlement.supplyAmount(),
			taxTypeSettlement.vatAmount(),
			aggregatedAt
		);
	}

	public TaxTypeSettlement toTaxTypeSettlement() {
		return TaxTypeSettlement.of(
			taxType,
			salesCount,
			refundCount,
			salesAmount,
			refundAmount,
			supplyAmount,
			vatAmount
		);
	}

	private void applyValues(
		TaxType taxType,
		long salesCount,
		long refundCount,
		long totalRecognizedOrderCount,
		long totalRefundedOrderCount,
		long salesAmount,
		long refundAmount,
		long netSalesAmount,
		long supplyAmount,
		long vatAmount,
		LocalDateTime aggregatedAt
	) {
		Objects.requireNonNull(aggregatedAt, "집계 시각은 필수입니다.");
		if (salesCount < 0 || refundCount < 0 || totalRecognizedOrderCount < 0 || totalRefundedOrderCount < 0) {
			throw new IllegalArgumentException("정산 건수는 0 이상이어야 합니다.");
		}
		if (salesAmount < 0 || refundAmount < 0) {
			throw new IllegalArgumentException("매출 인식액과 환불 차감액은 0원 이상이어야 합니다.");
		}
		if (Math.subtractExact(salesAmount, refundAmount) != netSalesAmount) {
			throw new IllegalArgumentException("순매출은 매출 인식액 - 환불 차감액과 일치해야 합니다.");
		}
		if (taxType == TaxType.TAX_FREE && vatAmount != 0L) {
			throw new IllegalArgumentException("면세 집계의 부가세는 항상 0원이어야 합니다.");
		}
		if (Math.addExact(supplyAmount, vatAmount) != netSalesAmount) {
			throw new IllegalArgumentException("공급가액 + 부가세는 순매출과 일치해야 합니다.");
		}

		this.salesCount = salesCount;
		this.refundCount = refundCount;
		this.totalRecognizedOrderCount = totalRecognizedOrderCount;
		this.totalRefundedOrderCount = totalRefundedOrderCount;
		this.salesAmount = salesAmount;
		this.refundAmount = refundAmount;
		this.netSalesAmount = netSalesAmount;
		this.supplyAmount = supplyAmount;
		this.vatAmount = vatAmount;
		this.aggregatedAt = aggregatedAt;
	}
}
