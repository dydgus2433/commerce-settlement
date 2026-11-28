package com.yonghyun.commerce_settle.batch;

import com.yonghyun.commerce_settle.service.DailySettlementBatchService;
import java.time.Clock;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 매일 00:10(Asia/Seoul)에 전일(D-1) 매출 정산 배치를 실행하는 스케줄러.
 *
 * <p>{@code settlement.batch.schedule.enabled=false}로 설정하면 스케줄링이 비활성화된다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DailySettlementScheduler {

	private final DailySettlementBatchService dailySettlementBatchService;
	private final Clock clock;

	@Scheduled(
		cron = "${settlement.batch.schedule.cron:0 10 0 * * *}",
		zone = "${settlement.batch.schedule.zone:Asia/Seoul}"
	)
	public JobExecution runYesterdaySettlement() {
		LocalDate targetDate = LocalDate.now(clock).minusDays(1);
		log.info("일 정산 정기 스케줄 실행 - targetDate={}", targetDate);

		JobExecution execution = dailySettlementBatchService.runForDate(targetDate);
		if (execution.getStatus() != BatchStatus.COMPLETED) {
			log.error(
				"일 정산 정기 스케줄 실패 - targetDate={}, executionId={}, status={}",
				targetDate,
				execution.getId(),
				execution.getStatus()
			);
		}
		return execution;
	}
}
