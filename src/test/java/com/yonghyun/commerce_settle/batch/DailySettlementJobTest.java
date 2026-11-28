package com.yonghyun.commerce_settle.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import com.yonghyun.commerce_settle.config.TimeConfig;
import com.yonghyun.commerce_settle.domain.entity.DailySettlementRecord;
import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.repository.DailySettlementRecordRepository;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.service.DailySettlementBatchService;
import com.yonghyun.commerce_settle.service.DailySettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.InvalidJobParametersException;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.test.JobOperatorTestUtils;
import org.springframework.batch.test.JobRepositoryTestUtils;
import org.springframework.batch.test.context.SpringBatchTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest
@SpringBatchTest
class DailySettlementJobTest {

	private static final ZoneId KST = TimeConfig.SETTLEMENT_ZONE;

	@Autowired
	private JobOperatorTestUtils jobOperatorTestUtils;

	@Autowired
	private JobRepositoryTestUtils jobRepositoryTestUtils;

	@Autowired
	private Job dailySettlementJob;

	@Autowired
	private JobRepository jobRepository;

	@Autowired
	private DailySettlementBatchService dailySettlementBatchService;

	@MockitoSpyBean
	private DailySettlementService dailySettlementService;

	@MockitoSpyBean
	private DailySettlementRecordRepository dailySettlementRecordRepository;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private ProductRepository productRepository;

	@BeforeEach
	void setUp() {
		jobOperatorTestUtils.setJob(dailySettlementJob);
		reset(dailySettlementService, dailySettlementRecordRepository);
		dailySettlementRecordRepository.deleteAll();
		orderRepository.deleteAll();
		productRepository.deleteAll();
	}

	@AfterEach
	void tearDown() {
		reset(dailySettlementService, dailySettlementRecordRepository);
		jobRepositoryTestUtils.removeJobExecutions();
	}

	@Test
	@DisplayName("일 정산 배치 Job 실행 결과는 3단계 DailySettlementService 계산 결과(주문 단위 VAT 스냅샷 합 포함)와 100% 일치한다")
	void jobPersistedRecordsMatchStage3AggregationExactly() {
		Product tenWonTaxable = productRepository.save(new Product("10원 과세 상품", 10L, TaxType.TAXABLE));
		Product book = productRepository.save(new Product("도메인 주도 설계", 30_000L, TaxType.TAX_FREE));

		// 과세 10원 주문 6건 (주문당 공급 9원, 부가세 1원 → 합계 공급 54원, 부가세 6원)
		for (int i = 0; i < 6; i++) {
			Order order = Order.create(List.of(OrderItem.from(tenWonTaxable, 1)), kstClock("2026-11-27T10:00:00"));
			order.ship(kstClock("2026-11-27T15:00:00"));
			order.deliver(kstClock("2026-11-28T11:00:00"));
			orderRepository.save(order);
		}
		// 혼합 과세·면세 주문 1건 (11/28 배송완료, 11/28 당일 환불 없음)
		Order mixed = Order.create(List.of(
			OrderItem.from(tenWonTaxable, 1),
			OrderItem.from(book, 2)
		), kstClock("2026-11-27T10:00:00"));
		mixed.ship(kstClock("2026-11-27T18:00:00"));
		mixed.deliver(kstClock("2026-11-28T14:00:00"));
		orderRepository.save(mixed);

		LocalDate targetDate = LocalDate.of(2026, 11, 28);
		DailySettlement expected = dailySettlementService.aggregate(targetDate);

		JobExecution execution = dailySettlementBatchService.runForDate(targetDate);

		assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		List<DailySettlementRecord> records =
			dailySettlementRecordRepository.findBySettlementDateOrderByTaxTypeAsc(targetDate);
		assertThat(records).hasSize(2);

		DailySettlementRecord taxable = records.stream()
			.filter(r -> r.getTaxType() == TaxType.TAXABLE)
			.findFirst()
			.orElseThrow();
		DailySettlementRecord taxFree = records.stream()
			.filter(r -> r.getTaxType() == TaxType.TAX_FREE)
			.findFirst()
			.orElseThrow();

		assertThat(taxable.getSalesCount()).isEqualTo(expected.taxable().recognizedOrderCount());
		assertThat(taxable.getRefundCount()).isEqualTo(expected.taxable().refundedOrderCount());
		assertThat(taxable.getTotalRecognizedOrderCount()).isEqualTo(expected.recognizedOrderCount());
		assertThat(taxable.getTotalRefundedOrderCount()).isEqualTo(expected.refundedOrderCount());
		assertThat(taxable.getSalesAmount()).isEqualTo(expected.taxable().salesAmount()).isEqualTo(70L);
		assertThat(taxable.getRefundAmount()).isEqualTo(expected.taxable().refundAmount()).isZero();
		assertThat(taxable.getNetSalesAmount()).isEqualTo(expected.taxable().netSalesAmount()).isEqualTo(70L);
		assertThat(taxable.getSupplyAmount()).isEqualTo(expected.taxable().supplyAmount()).isEqualTo(63L);
		assertThat(taxable.getVatAmount()).isEqualTo(expected.taxable().vatAmount()).isEqualTo(7L);
		assertThat(taxable.getAggregatedAt()).isNotNull();

		assertThat(taxFree.getSalesCount()).isEqualTo(expected.taxFree().recognizedOrderCount());
		assertThat(taxFree.getRefundCount()).isEqualTo(expected.taxFree().refundedOrderCount());
		assertThat(taxFree.getTotalRecognizedOrderCount()).isEqualTo(expected.recognizedOrderCount());
		assertThat(taxFree.getTotalRefundedOrderCount()).isEqualTo(expected.refundedOrderCount());
		assertThat(taxFree.getSalesAmount()).isEqualTo(expected.taxFree().salesAmount()).isEqualTo(60_000L);
		assertThat(taxFree.getRefundAmount()).isEqualTo(expected.taxFree().refundAmount()).isZero();
		assertThat(taxFree.getNetSalesAmount()).isEqualTo(expected.taxFree().netSalesAmount()).isEqualTo(60_000L);
		assertThat(taxFree.getSupplyAmount()).isEqualTo(expected.taxFree().supplyAmount()).isEqualTo(60_000L);
		assertThat(taxFree.getVatAmount()).isZero();
		assertThat(taxFree.getAggregatedAt()).isNotNull();
	}

	@Test
	@DisplayName("같은 날짜로 배치를 2회 연속 실행해도 유니크 제약 위반 없이 결과 행 수와 금액이 100% 동일하다(멱등성)")
	void runningJobTwiceForSameDateIsIdempotent() {
		Product keyboard = productRepository.save(new Product("기계식 키보드", 110_000L, TaxType.TAXABLE));
		Product book = productRepository.save(new Product("클린 코드", 33_000L, TaxType.TAX_FREE));

		Order order = Order.create(List.of(
			OrderItem.from(keyboard, 1),
			OrderItem.from(book, 1)
		), kstClock("2026-11-27T10:00:00"));
		order.ship(kstClock("2026-11-27T16:00:00"));
		order.deliver(kstClock("2026-11-28T13:00:00"));
		orderRepository.save(order);

		LocalDate targetDate = LocalDate.of(2026, 11, 28);

		JobExecution first = dailySettlementBatchService.runForDate(targetDate);
		List<DailySettlementRecord> afterFirst =
			dailySettlementRecordRepository.findBySettlementDateOrderByTaxTypeAsc(targetDate);

		JobExecution second = dailySettlementBatchService.runForDate(targetDate);
		List<DailySettlementRecord> afterSecond =
			dailySettlementRecordRepository.findBySettlementDateOrderByTaxTypeAsc(targetDate);

		assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		assertThat(second.getId()).isNotEqualTo(first.getId());

		assertThat(afterFirst).hasSize(2);
		assertThat(afterSecond).hasSize(2);
		assertThat(dailySettlementRecordRepository.count()).isEqualTo(2);

		for (int i = 0; i < 2; i++) {
			DailySettlementRecord r1 = afterFirst.get(i);
			DailySettlementRecord r2 = afterSecond.get(i);
			assertThat(r2.getId()).isEqualTo(r1.getId());
			assertThat(r2.getTaxType()).isEqualTo(r1.getTaxType());
			assertThat(r2.getSalesAmount()).isEqualTo(r1.getSalesAmount());
			assertThat(r2.getRefundAmount()).isEqualTo(r1.getRefundAmount());
			assertThat(r2.getNetSalesAmount()).isEqualTo(r1.getNetSalesAmount());
			assertThat(r2.getSupplyAmount()).isEqualTo(r1.getSupplyAmount());
			assertThat(r2.getVatAmount()).isEqualTo(r1.getVatAmount());
			assertThat(r2.getSalesCount()).isEqualTo(r1.getSalesCount());
			assertThat(r2.getRefundCount()).isEqualTo(r1.getRefundCount());
		}
	}

	@Test
	@DisplayName("1차 집계 후 해당 날짜 배송완료 주문이 환불되면 재실행 시 환불 차감·순매출·공급가액·부가세가 정확히 갱신된다")
	void rerunAfterLateRefundReflectsUpdatedDeductionAndVat() {
		Product keyboard = productRepository.save(new Product("무선 키보드", 110_000L, TaxType.TAXABLE));
		Product mouse = productRepository.save(new Product("무선 마우스", 55_000L, TaxType.TAXABLE));

		Order order1 = Order.create(List.of(OrderItem.from(keyboard, 1)), kstClock("2026-11-27T10:00:00"));
		order1.ship(kstClock("2026-11-27T14:00:00"));
		order1.deliver(kstClock("2026-11-28T10:00:00"));
		orderRepository.save(order1);

		Order order2 = Order.create(List.of(OrderItem.from(mouse, 1)), kstClock("2026-11-27T11:00:00"));
		order2.ship(kstClock("2026-11-27T15:00:00"));
		order2.deliver(kstClock("2026-11-28T12:00:00"));
		orderRepository.save(order2);

		LocalDate targetDate = LocalDate.of(2026, 11, 28);

		// 1차 배치 실행: 매출 165,000 / 환불 0 / 순매출 165,000 / 공급 150,000 / 부가세 15,000
		JobExecution firstRun = dailySettlementBatchService.runForDate(targetDate);
		assertThat(firstRun.getStatus()).isEqualTo(BatchStatus.COMPLETED);

		DailySettlementRecord taxableBefore = dailySettlementRecordRepository
			.findBySettlementDateAndTaxType(targetDate, TaxType.TAXABLE)
			.orElseThrow();
		assertThat(taxableBefore.getSalesAmount()).isEqualTo(165_000L);
		assertThat(taxableBefore.getRefundAmount()).isZero();
		assertThat(taxableBefore.getNetSalesAmount()).isEqualTo(165_000L);
		assertThat(taxableBefore.getSupplyAmount()).isEqualTo(150_000L);
		assertThat(taxableBefore.getVatAmount()).isEqualTo(15_000L);

		// 뒤늦게 11/28 당일 환불 건 반영
		Order reloaded = orderRepository.findById(order1.getId()).orElseThrow();
		reloaded.refund(kstClock("2026-11-28T23:30:00"));
		orderRepository.saveAndFlush(reloaded);

		// 2차 재실행: 매출 165,000 / 환불 110,000 / 순매출 55,000 / 공급 50,000 / 부가세 5,000
		JobExecution rerun = dailySettlementBatchService.runForDate(targetDate);
		assertThat(rerun.getStatus()).isEqualTo(BatchStatus.COMPLETED);

		DailySettlementRecord taxableAfter = dailySettlementRecordRepository
			.findBySettlementDateAndTaxType(targetDate, TaxType.TAXABLE)
			.orElseThrow();
		assertThat(dailySettlementRecordRepository.count()).isEqualTo(2);
		assertThat(taxableAfter.getSalesCount()).isEqualTo(2L);
		assertThat(taxableAfter.getRefundCount()).isEqualTo(1L);
		assertThat(taxableAfter.getSalesAmount()).isEqualTo(165_000L);
		assertThat(taxableAfter.getRefundAmount()).isEqualTo(110_000L);
		assertThat(taxableAfter.getNetSalesAmount()).isEqualTo(55_000L);
		assertThat(taxableAfter.getSupplyAmount()).isEqualTo(50_000L);
		assertThat(taxableAfter.getVatAmount()).isEqualTo(5_000L);
	}

	@Test
	@DisplayName("Asia/Seoul 자정 경계(23:59:59.999 vs 익일 00:00:00.000) 주문이 배치 실행 시 각 날짜에 정확히 분리 저장된다")
	void jobRespectsKstMidnightBoundary() {
		Product speaker = productRepository.save(new Product("스피커", 22_000L, TaxType.TAXABLE));

		// 11/28 23:59:59.999 KST == 11/28 14:59:59.999 UTC
		Order beforeMidnight = Order.create(List.of(OrderItem.from(speaker, 1)), kstClock("2026-11-27T10:00:00"));
		beforeMidnight.ship(kstClock("2026-11-28T09:00:00"));
		beforeMidnight.deliver(Clock.fixed(Instant.parse("2026-11-28T14:59:59.999Z"), KST));
		orderRepository.save(beforeMidnight);

		// 11/29 00:00:00.000 KST == 11/28 15:00:00.000 UTC
		Order atMidnight = Order.create(List.of(OrderItem.from(speaker, 2)), kstClock("2026-11-27T10:00:00"));
		atMidnight.ship(kstClock("2026-11-28T09:00:00"));
		atMidnight.deliver(Clock.fixed(Instant.parse("2026-11-28T15:00:00.000Z"), KST));
		orderRepository.save(atMidnight);

		LocalDate nov28 = LocalDate.of(2026, 11, 28);
		LocalDate nov29 = LocalDate.of(2026, 11, 29);

		assertThat(dailySettlementBatchService.runForDate(nov28).getStatus()).isEqualTo(BatchStatus.COMPLETED);
		assertThat(dailySettlementBatchService.runForDate(nov29).getStatus()).isEqualTo(BatchStatus.COMPLETED);

		DailySettlementRecord nov28Taxable = dailySettlementRecordRepository
			.findBySettlementDateAndTaxType(nov28, TaxType.TAXABLE)
			.orElseThrow();
		DailySettlementRecord nov29Taxable = dailySettlementRecordRepository
			.findBySettlementDateAndTaxType(nov29, TaxType.TAXABLE)
			.orElseThrow();

		assertThat(nov28Taxable.getSalesAmount()).isEqualTo(22_000L);
		assertThat(nov28Taxable.getSupplyAmount()).isEqualTo(20_000L);
		assertThat(nov28Taxable.getVatAmount()).isEqualTo(2_000L);

		assertThat(nov29Taxable.getSalesAmount()).isEqualTo(44_000L);
		assertThat(nov29Taxable.getSupplyAmount()).isEqualTo(40_000L);
		assertThat(nov29Taxable.getVatAmount()).isEqualTo(4_000L);
	}

	@Test
	@DisplayName("주문 데이터가 없는 날짜로 배치를 실행하면 0원 레코드(TAXABLE·TAX_FREE)가 저장되고 COMPLETED로 종료된다")
	void jobCompletesAndSavesZeroRowsWhenNoOrdersExist() {
		LocalDate emptyDate = LocalDate.of(2026, 11, 20);

		JobExecution execution = dailySettlementBatchService.runForDate(emptyDate);

		assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		List<DailySettlementRecord> records =
			dailySettlementRecordRepository.findBySettlementDateOrderByTaxTypeAsc(emptyDate);
		assertThat(records).hasSize(2);
		assertThat(records).allSatisfy(record -> {
			assertThat(record.getSalesCount()).isZero();
			assertThat(record.getRefundCount()).isZero();
			assertThat(record.getSalesAmount()).isZero();
			assertThat(record.getRefundAmount()).isZero();
			assertThat(record.getNetSalesAmount()).isZero();
			assertThat(record.getSupplyAmount()).isZero();
			assertThat(record.getVatAmount()).isZero();
			assertThat(record.getAggregatedAt()).isNotNull();
		});
	}

	@Test
	@DisplayName("집계 도중 예외가 발생하면 JobExecution이 FAILED로 메타 테이블에 기록되고 결과 테이블이 오염되지 않으며, 재실행 시 COMPLETED로 복구된다")
	void failedExecutionIsRecordedAndCanRecoverOnRerun() {
		Product item = productRepository.save(new Product("모니터", 220_000L, TaxType.TAXABLE));
		Order order = Order.create(List.of(OrderItem.from(item, 1)), kstClock("2026-11-27T10:00:00"));
		order.ship(kstClock("2026-11-27T15:00:00"));
		order.deliver(kstClock("2026-11-28T13:00:00"));
		orderRepository.save(order);

		LocalDate targetDate = LocalDate.of(2026, 11, 28);

		// 1차 실행: 의존성 장애 시뮬레이션
		doThrow(new IllegalStateException("일시적 정산 집계 장애"))
			.when(dailySettlementService)
			.aggregate(targetDate);

		JobExecution failedExecution = dailySettlementBatchService.runForDate(targetDate);

		assertThat(failedExecution.getStatus()).isEqualTo(BatchStatus.FAILED);
		assertThat(failedExecution.getAllFailureExceptions())
			.anySatisfy(ex -> assertThat(ex).hasMessageContaining("일시적 정산 집계 장애"));

		// Spring Batch 메타 테이블(JobRepository)에 FAILED 이력이 영속화되었는지 확인
		JobExecution persistedFailed = jobRepository.getJobExecution(failedExecution.getId());
		assertThat(persistedFailed).isNotNull();
		assertThat(persistedFailed.getStatus()).isEqualTo(BatchStatus.FAILED);

		// 정산 결과 테이블은 오염되지 않고 비어 있어야 함
		assertThat(dailySettlementRecordRepository.findBySettlementDateOrderByTaxTypeAsc(targetDate)).isEmpty();

		// 장애 해소 후 동일 날짜 재실행 → COMPLETED 복구 및 정산 결과 저장
		reset(dailySettlementService);
		JobExecution recoveredExecution = dailySettlementBatchService.runForDate(targetDate);

		assertThat(recoveredExecution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		assertThat(recoveredExecution.getId()).isNotEqualTo(failedExecution.getId());

		DailySettlementRecord taxable = dailySettlementRecordRepository
			.findBySettlementDateAndTaxType(targetDate, TaxType.TAXABLE)
			.orElseThrow();
		assertThat(taxable.getSalesAmount()).isEqualTo(220_000L);
		assertThat(taxable.getSupplyAmount()).isEqualTo(200_000L);
		assertThat(taxable.getVatAmount()).isEqualTo(20_000L);
	}

	@Test
	@DisplayName("Step 트랜잭션 원자성: TAXABLE 행 저장 후 TAX_FREE 행 저장 중 예외가 발생하면 전체 롤백되어 부분 커밋이 남지 않는다")
	void stepRollsBackAllPersistedRowsOnMidStepFailure() {
		Product item = productRepository.save(new Product("노트북 거치대", 44_000L, TaxType.TAXABLE));
		Order order = Order.create(List.of(OrderItem.from(item, 1)), kstClock("2026-11-27T10:00:00"));
		order.ship(kstClock("2026-11-27T15:00:00"));
		order.deliver(kstClock("2026-11-28T13:00:00"));
		orderRepository.save(order);

		LocalDate targetDate = LocalDate.of(2026, 11, 28);

		// TAXABLE 행은 실제 DB에 saveAndFlush된 뒤, TAX_FREE 행 저장 시 예외 발생
		doThrow(new RuntimeException("면세 행 저장 중 강제 장애"))
			.when(dailySettlementRecordRepository)
			.saveAndFlush(argThat(record -> record != null && record.getTaxType() == TaxType.TAX_FREE));

		JobExecution failedExecution = dailySettlementBatchService.runForDate(targetDate);

		assertThat(failedExecution.getStatus()).isEqualTo(BatchStatus.FAILED);
		verify(dailySettlementRecordRepository)
			.saveAndFlush(argThat(record -> record != null && record.getTaxType() == TaxType.TAXABLE));
		// 첫 번째로 flush된 TAXABLE 행까지 모두 롤백되어 부분 커밋이 없어야 함
		assertThat(dailySettlementRecordRepository.findBySettlementDateOrderByTaxTypeAsc(targetDate)).isEmpty();

		// 장애 해소 후 재실행하면 두 행 모두 정상 커밋
		reset(dailySettlementRecordRepository);
		JobExecution recovered = dailySettlementBatchService.runForDate(targetDate);

		assertThat(recovered.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		assertThat(dailySettlementRecordRepository.findBySettlementDateOrderByTaxTypeAsc(targetDate)).hasSize(2);
	}

	@Test
	@DisplayName("스케줄러는 주입된 Asia/Seoul Clock 기준 전일(D-1) 정산 배치를 실행한다")
	void schedulerRunsBatchForYesterdayInKst() {
		Product item = productRepository.save(new Product("키캡 세트", 33_000L, TaxType.TAXABLE));
		Order order = Order.create(List.of(OrderItem.from(item, 1)), kstClock("2026-11-27T10:00:00"));
		order.ship(kstClock("2026-11-27T14:00:00"));
		order.deliver(kstClock("2026-11-28T20:00:00"));
		orderRepository.save(order);

		// 2026-11-29 00:10:00 KST (== 2026-11-28 15:10:00 UTC) → 전일은 2026-11-28
		Clock scheduledClock = Clock.fixed(Instant.parse("2026-11-28T15:10:00Z"), KST);
		DailySettlementScheduler scheduler = new DailySettlementScheduler(dailySettlementBatchService, scheduledClock);

		JobExecution execution = scheduler.runYesterdaySettlement();

		assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		assertThat(execution.getJobParameters().getString(DailySettlementJobConfig.PARAM_TARGET_DATE))
			.isEqualTo("2026-11-28");
		DailySettlementRecord taxable = dailySettlementRecordRepository
			.findBySettlementDateAndTaxType(LocalDate.of(2026, 11, 28), TaxType.TAXABLE)
			.orElseThrow();
		assertThat(taxable.getSalesAmount()).isEqualTo(33_000L);
		assertThat(taxable.getSupplyAmount()).isEqualTo(30_000L);
		assertThat(taxable.getVatAmount()).isEqualTo(3_000L);
	}

	@Test
	@DisplayName("필수 Job 파라미터 targetDate가 누락되거나 형식이 잘못되면 InvalidJobParametersException으로 거절된다")
	void invalidTargetDateJobParameterIsRejected() {
		JobParameters missingParams = new JobParametersBuilder()
			.addString(DailySettlementJobConfig.PARAM_RUN_ID, "test-missing")
			.toJobParameters();
		JobParameters invalidParams = new JobParametersBuilder()
			.addString(DailySettlementJobConfig.PARAM_TARGET_DATE, "20261128")
			.addString(DailySettlementJobConfig.PARAM_RUN_ID, "test-invalid")
			.toJobParameters();

		assertThatThrownBy(() -> jobOperatorTestUtils.startJob(missingParams))
			.isInstanceOf(InvalidJobParametersException.class);
		assertThatThrownBy(() -> jobOperatorTestUtils.startJob(invalidParams))
			.isInstanceOf(InvalidJobParametersException.class);
	}

	private static Clock kstClock(String localDateTimeIso) {
		Instant instant = LocalDateTime.parse(localDateTimeIso).atZone(KST).toInstant();
		return Clock.fixed(instant, KST);
	}
}
