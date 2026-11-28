package com.yonghyun.commerce_settle.service;

import com.yonghyun.commerce_settle.batch.DailySettlementJobConfig;
import com.yonghyun.commerce_settle.dto.DailySettlementRerunResponse;
import com.yonghyun.commerce_settle.dto.DailySettlementResponse;
import com.yonghyun.commerce_settle.exception.SettlementBatchExecutionException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobExecutionException;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.stereotype.Service;

/**
 * 일 정산 Spring Batch Job 실행 및 수동 재실행을 담당하는 서비스.
 *
 * <p>동일 {@code targetDate}를 여러 번 재실행할 수 있도록 고유 식별 파라미터 {@code runId}(UUID)를
 * 함께 전달해 {@code JobInstanceAlreadyCompleteException}을 방지하면서 모든 실행 이력을 메타 테이블에 보존한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DailySettlementBatchService {

	private final JobOperator jobOperator;
	private final Job dailySettlementJob;
	private final DailySettlementQueryService dailySettlementQueryService;
	private final Clock clock;

	/**
	 * 지정한 {@code targetDate}에 대해 일 정산 Batch Job을 실행한다.
	 */
	public JobExecution runForDate(LocalDate targetDate) {
		Objects.requireNonNull(targetDate, "정산 대상일은 필수입니다.");

		String runId = UUID.randomUUID().toString();
		JobParameters jobParameters = new JobParametersBuilder()
			.addString(DailySettlementJobConfig.PARAM_TARGET_DATE, targetDate.toString(), true)
			.addString(DailySettlementJobConfig.PARAM_RUN_ID, runId, true)
			.toJobParameters();

		try {
			return jobOperator.start(dailySettlementJob, jobParameters);
		} catch (JobExecutionException ex) {
			log.error("일 정산 배치 실행 기동 실패 - targetDate={}, runId={}, cause={}", targetDate, runId, ex.getMessage(), ex);
			throw new SettlementBatchExecutionException(
				targetDate,
				null,
				"일 정산 배치를 시작하지 못했습니다. targetDate=" + targetDate,
				ex
			);
		}
	}

	/**
	 * 이미 마감된 과거 일자({@code targetDate < today(Asia/Seoul)})의 일 정산을 수동 재실행한다.
	 */
	public DailySettlementRerunResponse rerun(LocalDate targetDate) {
		Objects.requireNonNull(targetDate, "정산 대상일은 필수입니다.");

		LocalDate today = LocalDate.now(clock);
		if (!targetDate.isBefore(today)) {
			throw new IllegalArgumentException(
				"아직 마감되지 않은 날짜는 일 정산을 실행할 수 없습니다. 요청일: " + targetDate + ", 기준일(오늘): " + today
			);
		}

		JobExecution execution = runForDate(targetDate);
		if (execution.getStatus() != BatchStatus.COMPLETED) {
			List<Throwable> failures = execution.getAllFailureExceptions();
			Throwable primaryCause = failures.isEmpty() ? null : failures.getFirst();
			throw new SettlementBatchExecutionException(
				targetDate,
				execution.getId(),
				"일 정산 배치 실행이 실패했습니다. targetDate=" + targetDate + ", executionId=" + execution.getId(),
				primaryCause
			);
		}

		DailySettlementResponse settlement = dailySettlementQueryService.getDailySettlement(targetDate);
		return DailySettlementRerunResponse.of(execution, targetDate, settlement);
	}
}
