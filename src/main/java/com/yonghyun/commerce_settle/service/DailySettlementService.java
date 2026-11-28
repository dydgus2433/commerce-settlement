package com.yonghyun.commerce_settle.service;

import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlementCalculator;
import com.yonghyun.commerce_settle.dto.DailySettlementResponse;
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
 * 일 단위 정산 집계 및 조회 서비스.
 *
 * <p>4단계 일 배치 잡은 {@link #aggregate(LocalDate)} 또는 {@link #aggregateYesterday()}를
 * 그대로 호출해 정산 결과를 얻고, 대상일 기준 멱등 재집계(upsert)에 활용할 수 있다.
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

	/**
	 * 지정한 정산 기준일의 일 정산 조회 API 응답 DTO를 반환한다.
	 */
	public DailySettlementResponse getDailySettlement(LocalDate settlementDate) {
		return DailySettlementResponse.from(aggregate(settlementDate));
	}
}
