package com.yonghyun.commerce_settle.batch;

import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.stereotype.Component;

/**
 * 일 정산 배치 Job 시작·완료·실패 시 구조화된 로그를 남기는 리스너.
 */
@Slf4j
@Component
public class DailySettlementJobExecutionListener implements JobExecutionListener {

	@Override
	public void beforeJob(JobExecution jobExecution) {
		String targetDate = jobExecution.getJobParameters().getString(DailySettlementJobConfig.PARAM_TARGET_DATE);
		String runId = jobExecution.getJobParameters().getString(DailySettlementJobConfig.PARAM_RUN_ID);
		log.info(
			"일 정산 배치 Job 시작 - jobName={}, executionId={}, targetDate={}, runId={}",
			jobExecution.getJobInstance().getJobName(),
			jobExecution.getId(),
			targetDate,
			runId
		);
	}

	@Override
	public void afterJob(JobExecution jobExecution) {
		String jobName = jobExecution.getJobInstance().getJobName();
		long executionId = jobExecution.getId();
		String targetDate = jobExecution.getJobParameters().getString(DailySettlementJobConfig.PARAM_TARGET_DATE);
		String runId = jobExecution.getJobParameters().getString(DailySettlementJobConfig.PARAM_RUN_ID);

		if (jobExecution.getStatus() == BatchStatus.COMPLETED) {
			log.info(
				"일 정산 배치 Job 완료 - jobName={}, executionId={}, targetDate={}, runId={}, status={}",
				jobName,
				executionId,
				targetDate,
				runId,
				jobExecution.getStatus()
			);
			return;
		}

		List<Throwable> failureExceptions = jobExecution.getAllFailureExceptions();
		Throwable primaryCause = failureExceptions.isEmpty() ? null : failureExceptions.getFirst();
		String causeMessage = primaryCause != null
			? primaryCause.getClass().getSimpleName() + ": " + primaryCause.getMessage()
			: jobExecution.getExitStatus().getExitDescription();

		log.error(
			"일 정산 배치 Job 실패 - jobName={}, executionId={}, targetDate={}, runId={}, status={}, exitCode={}, cause={}",
			jobName,
			executionId,
			targetDate,
			runId,
			jobExecution.getStatus(),
			jobExecution.getExitStatus().getExitCode(),
			causeMessage,
			primaryCause
		);
	}
}
