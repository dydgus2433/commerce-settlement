package com.yonghyun.commerce_settle.batch;

import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.service.DailySettlementService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.stereotype.Component;

/**
 * 지정된 {@code targetDate}의 일 정산을 계산하고 결과 테이블에 멱등 저장하는 Tasklet.
 *
 * <p>정산 규칙의 단일 진실 공급원(Single Source of Truth)을 유지하기 위해
 * 3단계에서 구현한 {@link DailySettlementService#aggregate(LocalDate)}를 그대로 호출한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DailySettlementTasklet implements Tasklet {

	private final DailySettlementService dailySettlementService;
	private final DailySettlementStore dailySettlementStore;
	private final Clock clock;

	@Override
	public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
		String targetDateParam = chunkContext.getStepContext()
			.getStepExecution()
			.getJobParameters()
			.getString(DailySettlementJobConfig.PARAM_TARGET_DATE);
		if (targetDateParam == null || targetDateParam.isBlank()) {
			throw new IllegalArgumentException("필수 Job 파라미터 targetDate가 누락되었습니다.");
		}

		LocalDate targetDate = LocalDate.parse(targetDateParam);
		DailySettlement settlement = dailySettlementService.aggregate(targetDate);
		LocalDateTime aggregatedAt = LocalDateTime.now(clock);

		dailySettlementStore.upsert(settlement, aggregatedAt);

		log.info(
			"일 정산 집계 저장 완료 - targetDate={}, recognizedOrders={}, refundedOrders={}, netSales={}, supply={}, vat={}, aggregatedAt={}",
			targetDate,
			settlement.recognizedOrderCount(),
			settlement.refundedOrderCount(),
			settlement.totalNetSalesAmount(),
			settlement.totalSupplyAmount(),
			settlement.totalVatAmount(),
			aggregatedAt
		);
		return RepeatStatus.FINISHED;
	}
}
