package com.yonghyun.commerce_settle.dto;

import java.time.LocalDate;
import org.springframework.batch.core.job.JobExecution;

public record DailySettlementRerunResponse(
	long executionId,
	String jobName,
	String status,
	LocalDate targetDate,
	DailySettlementResponse settlement
) {

	public static DailySettlementRerunResponse of(
		JobExecution execution,
		LocalDate targetDate,
		DailySettlementResponse settlement
	) {
		return new DailySettlementRerunResponse(
			execution.getId(),
			execution.getJobInstance().getJobName(),
			execution.getStatus().name(),
			targetDate,
			settlement
		);
	}
}
