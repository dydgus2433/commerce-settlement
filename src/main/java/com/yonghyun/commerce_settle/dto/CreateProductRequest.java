package com.yonghyun.commerce_settle.dto;

import com.yonghyun.commerce_settle.domain.entity.TaxType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CreateProductRequest(
	@NotBlank(message = "상품명은 필수입니다.")
	String name,

	@NotNull(message = "상품 가격은 필수입니다.")
	@Positive(message = "상품 가격은 0원보다 커야 합니다.")
	Long price,

	@NotNull(message = "과세 구분은 필수입니다.")
	TaxType taxType
) {
}
