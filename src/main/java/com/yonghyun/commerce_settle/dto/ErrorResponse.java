package com.yonghyun.commerce_settle.dto;

import java.time.LocalDateTime;
import java.util.List;

public record ErrorResponse(
	String code,
	String message,
	List<FieldErrorDetail> fieldErrors,
	LocalDateTime timestamp
) {

	public static ErrorResponse of(String code, String message) {
		return new ErrorResponse(code, message, List.of(), LocalDateTime.now());
	}

	public static ErrorResponse of(String code, String message, List<FieldErrorDetail> fieldErrors) {
		return new ErrorResponse(code, message, fieldErrors, LocalDateTime.now());
	}

	public record FieldErrorDetail(String field, String message) {
	}
}
