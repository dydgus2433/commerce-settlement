package com.yonghyun.commerce_settle.service;

import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlementCalculator;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 일 단위 정산 집계 도메인 서비스(정산 규칙의 단일 진실 공급원).
 *
 * <p>4단계 일 정산 배치 Step({@code DailySettlementTasklet})이 {@link #aggregate(LocalDate)}를
 * 직접 호출해 정산 결과를 계산하고 {@code daily_settlement_records}에 멱등 영속화(upsert)한다.
 * 저장된 결과 조회는 {@link DailySettlementQueryService}가 담당한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DailySettlementService {

	private final OrderRepository orderRepository;
	private final DailySettlementCalculator dailySettlementCalculator;
	private final Clock clock;

	/**
	 * 지정한 정산 기준일(Asia/Seoul)의 일 단위 정산을 집계한다.
	 * 동일 기준일로 반복 호출해도 부작용 없이 항상 같은 결과를 반환한다(멱등).
	 */
	public DailySettlement aggregate(LocalDate settlementDate) {
		Objects.requireNonNull(settlementDate, "정산 기준일은 필수입니다.");

		LocalDateTime startInclusive = settlementDate.atStartOfDay();
		LocalDateTime endExclusive = settlementDate.plusDays(1).atStartOfDay();

		Map<Long, Order> targetOrders = new LinkedHashMap<>();
		orderRepository.findDeliveredOrdersBetween(startInclusive, endExclusive)
			.forEach(order -> targetOrders.put(order.getId(), order));
		orderRepository.findRefundedOrdersBetween(startInclusive, endExclusive)
			.forEach(order -> targetOrders.put(order.getId(), order));

		return dailySettlementCalculator.calculate(settlementDate, targetOrders.values());
	}

	/**
	 * 주입된 {@link Clock}(Asia/Seoul) 기준 전일(D-1)의 일 단위 정산을 집계한다.
	 */
	public DailySettlement aggregateYesterday() {
		LocalDate yesterday = LocalDate.now(clock).minusDays(1);
		return aggregate(yesterday);
	}
}
