package com.yonghyun.commerce_settle.domain.entity;

/**
 * 상품 및 주문상품의 과세 구분.
 * 추후 정산 단계에서 과세·면세 매출을 분리 집계하기 위해 1단계부터 보관한다.
 */
public enum TaxType {
	TAXABLE,
	TAX_FREE
}
