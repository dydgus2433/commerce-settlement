package com.yonghyun.commerce_settle.exception;

import com.yonghyun.commerce_settle.domain.entity.IllegalOrderStatusTransitionException;
import com.yonghyun.commerce_settle.dto.ErrorResponse;
import com.yonghyun.commerce_settle.dto.ErrorResponse.FieldErrorDetail;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ErrorResponse> handleValidationException(MethodArgumentNotValidException ex) {
		List<FieldErrorDetail> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
			.map(error -> new FieldErrorDetail(error.getField(), error.getDefaultMessage()))
			.toList();
		String message = fieldErrors.isEmpty()
			? "요청 값이 올바르지 않습니다."
			: fieldErrors.getFirst().message();
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of("VALIDATION_ERROR", message, fieldErrors));
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<ErrorResponse> handleIllegalArgumentException(IllegalArgumentException ex) {
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of("INVALID_REQUEST", ex.getMessage()));
	}

	@ExceptionHandler(ArithmeticException.class)
	public ResponseEntity<ErrorResponse> handleArithmeticException(ArithmeticException ex) {
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of("INVALID_REQUEST", "주문 금액 계산 범위를 초과했습니다."));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ErrorResponse> handleMessageNotReadable(HttpMessageNotReadableException ex) {
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of("INVALID_REQUEST", "요청 본문을 해석할 수 없습니다. 입력 형식과 값을 확인해 주세요."));
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of("INVALID_REQUEST", "잘못된 요청 파라미터 형식입니다: " + ex.getName()));
	}

	@ExceptionHandler(MissingServletRequestParameterException.class)
	public ResponseEntity<ErrorResponse> handleMissingServletRequestParameter(
		MissingServletRequestParameterException ex
	) {
		return ResponseEntity.badRequest()
			.body(ErrorResponse.of("INVALID_REQUEST", "필수 요청 파라미터가 누락되었습니다: " + ex.getParameterName()));
	}

	@ExceptionHandler(ResourceNotFoundException.class)
	public ResponseEntity<ErrorResponse> handleResourceNotFound(ResourceNotFoundException ex) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
			.body(ErrorResponse.of("NOT_FOUND", ex.getMessage()));
	}

	@ExceptionHandler(IllegalOrderStatusTransitionException.class)
	public ResponseEntity<ErrorResponse> handleIllegalOrderStatusTransition(
		IllegalOrderStatusTransitionException ex
	) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
			.body(ErrorResponse.of("ILLEGAL_STATUS_TRANSITION", ex.getMessage()));
	}

	@ExceptionHandler(SettlementBatchExecutionException.class)
	public ResponseEntity<ErrorResponse> handleSettlementBatchExecutionException(
		SettlementBatchExecutionException ex
	) {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(ErrorResponse.of("BATCH_EXECUTION_FAILED", ex.getMessage()));
	}
}
