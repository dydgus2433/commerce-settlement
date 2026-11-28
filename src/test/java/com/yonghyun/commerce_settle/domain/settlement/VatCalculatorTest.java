package com.yonghyun.commerce_settle.domain.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.settlement.VatCalculator.VatSplit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class VatCalculatorTest {

	@ParameterizedTest(name = "과세 순매출 {0}원 → 공급가액 {1}원, 부가세 {2}원")
	@CsvSource({
		"0, 0, 0",
		"5, 5, 0",
		"6, 5, 1",
		"1000, 909, 91",
		"10000, 9091, 909",
		"11000, 10000, 1000",
		"89000, 80909, 8091",
		"-5, -5, 0",
		"-6, -5, -1",
		"-1000, -909, -91",
		"-10000, -9091, -909",
		"-11000, -10000, -1000",
		"-89000, -80909, -8091"
	})
	@DisplayName("과세(TAXABLE) 순매출은 1/11 HALF_UP 반올림으로 부가세를 분리하고 항상 공급가액 + 부가세 == 순매출을 만족한다")
	void taxableVatRoundingAndIdentity(long netAmount, long expectedSupply, long expectedVat) {
		VatSplit split = VatCalculator.split(TaxType.TAXABLE, netAmount);

		assertThat(split.supplyAmount()).isEqualTo(expectedSupply);
		assertThat(split.vatAmount()).isEqualTo(expectedVat);
		assertThat(split.supplyAmount() + split.vatAmount()).isEqualTo(netAmount);
	}

	@ParameterizedTest(name = "순매출 ±{0}원의 부호 대칭 검증")
	@ValueSource(longs = {1L, 5L, 6L, 10L, 11L, 1_000L, 10_000L, 99_999L, 1_234_567L})
	@DisplayName("과세 음수 순매출의 공급가액·부가세는 양수 순매출과 정확히 부호 대칭이다")
	void taxableNegativeAmountIsSignSymmetric(long amount) {
		VatSplit positive = VatCalculator.split(TaxType.TAXABLE, amount);
		VatSplit negative = VatCalculator.split(TaxType.TAXABLE, -amount);

		assertThat(negative.vatAmount()).isEqualTo(-positive.vatAmount());
		assertThat(negative.supplyAmount()).isEqualTo(-positive.supplyAmount());
		assertThat(positive.supplyAmount() + positive.vatAmount()).isEqualTo(amount);
		assertThat(negative.supplyAmount() + negative.vatAmount()).isEqualTo(-amount);
	}

	@ParameterizedTest(name = "면세 순매출 {0}원 → 공급가액 {0}원, 부가세 0원")
	@ValueSource(longs = {0L, 5L, 6L, 28_000L, -28_000L, -100_000L})
	@DisplayName("면세(TAX_FREE)는 양수·0·음수 순매출 모두 부가세가 0원이고 공급가액이 순매출과 같다")
	void taxFreeHasZeroVat(long netAmount) {
		VatSplit split = VatCalculator.split(TaxType.TAX_FREE, netAmount);

		assertThat(split.supplyAmount()).isEqualTo(netAmount);
		assertThat(split.vatAmount()).isZero();
		assertThat(split.supplyAmount() + split.vatAmount()).isEqualTo(netAmount);
	}

	@Test
	@DisplayName("과세 구분이 null이면 예외가 발생한다")
	void failsWhenTaxTypeIsNull() {
		assertThatThrownBy(() -> VatCalculator.split(null, 10_000L))
			.isInstanceOf(IllegalArgumentException.class);
	}
}
