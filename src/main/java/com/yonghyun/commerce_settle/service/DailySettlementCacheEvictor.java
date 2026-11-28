package com.yonghyun.commerce_settle.service;

import com.yonghyun.commerce_settle.config.CacheConfig;
import java.time.LocalDate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Component;

/**
 * 일 정산 조회 캐시({@code settlement:daily:{date}}) 무효화를 담당하는 컴포넌트.
 *
 * <p>Spring Cache AOP({@link CacheEvict})를 경유하므로 Redis 장애 시에도
 * {@link com.yonghyun.commerce_settle.config.GracefulCacheErrorHandler}가 예외를 흡수해
 * 배치 및 수동 재실행이 실패하지 않도록 보장한다.
 */
@Slf4j
@Component
public class DailySettlementCacheEvictor {

	@CacheEvict(
		cacheNames = CacheConfig.DAILY_SETTLEMENT_CACHE,
		key = "#settlementDate.toString()"
	)
	public void evict(LocalDate settlementDate) {
		log.debug("일 정산 캐시 무효화 - cache={}, key={}", CacheConfig.DAILY_SETTLEMENT_CACHE, settlementDate);
	}
}
