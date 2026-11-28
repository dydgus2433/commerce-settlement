package com.yonghyun.commerce_settle.exception;

import java.time.LocalDate;
import lombok.Getter;

@Getter
public class SettlementBatchExecutionException extends RuntimeException {

	private final LocalDate targetDate;
	private final Long executionId;

	public SettlementBatchExecutionException(LocalDate targetDate, Long executionId, String message) {
		super(message);
		this.targetDate = targetDate;
		this.executionId = executionId;
	}

	public SettlementBatchExecutionException(LocalDate targetDate, Long executionId, String message, Throwable cause) {
		super(message, cause);
		this.targetDate = targetDate;
		this.executionId = executionId;
	}
}
