package com.yonghyun.commerce_settle.domain.settlement;

import com.yonghyun.commerce_settle.domain.entity.TaxType;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 부가세(VAT) 포함 금액에서 공급가액과 부가세를 원 단위 정수로 분리한다.
 *
 * <p>이 시스템에서는 영수증·세금계산서 실무 기준에 따라 일 합계가 아닌 <b>주문 생성 시점의 주문 단위 과세 금액</b>에
 * 본 계산기를 적용해 {@link com.yonghyun.commerce_settle.domain.entity.Order} 스냅샷으로 저장한다.
 *
 * <ul>
 *   <li>과세({@link TaxType#TAXABLE}): 부가세 10% 포함가 기준으로 {@code vat = roundHalfUp(amount / 11)}</li>
 *   <li>공급가액: {@code supplyAmount = amount - vat}로 계산해 항상 {@code supplyAmount + vat == amount} 항등식을 보장한다</li>
 *   <li>음수 금액: {@link RoundingMode#HALF_UP}은 0에서 멀어지는 반올림이므로 {@code vat(-x) == -vat(x)} 부호 대칭이 유지된다</li>
 *   <li>면세({@link TaxType#TAX_FREE}): {@code vat = 0}, {@code supplyAmount = amount}</li>
 * </ul>
 */
public final class VatCalculator {

	private static final BigDecimal VAT_DIVISOR = BigDecimal.valueOf(11);

	private VatCalculator() {
	}

	public static VatSplit split(TaxType taxType, long netAmount) {
		if (taxType == null) {
			throw new IllegalArgumentException("과세 구분은 필수입니다.");
		}
		if (taxType == TaxType.TAX_FREE) {
			return new VatSplit(netAmount, 0L);
		}
		long vatAmount = BigDecimal.valueOf(netAmount)
			.divide(VAT_DIVISOR, 0, RoundingMode.HALF_UP)
			.longValueExact();
		long supplyAmount = Math.subtractExact(netAmount, vatAmount);
		return new VatSplit(supplyAmount, vatAmount);
	}

	public record VatSplit(long supplyAmount, long vatAmount) {
	}
}
