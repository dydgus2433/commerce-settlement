package com.yonghyun.commerce_settle.batch;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.InvalidJobParametersException;
import org.springframework.batch.core.job.parameters.JobParametersValidator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 일 단위 매출 정산 Spring Batch Job / Step 구성.
 *
 * <p>Spring Boot 4.1 + Spring Batch 6 환경에서는 {@code spring-boot-starter-batch-jdbc}의
 * 자동 설정이 JDBC {@link JobRepository}와 {@code JobOperator}를 구성하므로
 * {@code @EnableBatchProcessing}을 명시하지 않는다.
 */
@Configuration
public class DailySettlementJobConfig {

	public static final String JOB_NAME = "dailySettlementJob";
	public static final String STEP_NAME = "aggregateDailySettlementStep";
	public static final String PARAM_TARGET_DATE = "targetDate";
	public static final String PARAM_RUN_ID = "runId";

	@Bean
	public Job dailySettlementJob(
		JobRepository jobRepository,
		Step aggregateDailySettlementStep,
		DailySettlementJobExecutionListener jobExecutionListener
	) {
		return new JobBuilder(JOB_NAME, jobRepository)
			.validator(dailySettlementJobParametersValidator())
			.listener(jobExecutionListener)
			.start(aggregateDailySettlementStep)
			.build();
	}

	@Bean
	public Step aggregateDailySettlementStep(
		JobRepository jobRepository,
		DailySettlementTasklet dailySettlementTasklet,
		PlatformTransactionManager transactionManager
	) {
		return new StepBuilder(STEP_NAME, jobRepository)
			.tasklet(dailySettlementTasklet, transactionManager)
			.build();
	}

	@Bean
	public JobParametersValidator dailySettlementJobParametersValidator() {
		return parameters -> {
			String targetDate = parameters == null ? null : parameters.getString(PARAM_TARGET_DATE);
			if (targetDate == null || targetDate.isBlank()) {
				throw new InvalidJobParametersException("필수 Job 파라미터 targetDate(YYYY-MM-DD)가 필요합니다.");
			}
			try {
				LocalDate.parse(targetDate);
			} catch (DateTimeParseException ex) {
				throw new InvalidJobParametersException(
					"Job 파라미터 targetDate는 YYYY-MM-DD 형식이어야 합니다: " + targetDate
				);
			}
		};
	}
}
