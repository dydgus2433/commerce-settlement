package com.yonghyun.commerce_settle.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 일 정산 캐시 설정 프로퍼티({@code settlement.cache.*}).
 */
@ConfigurationProperties(prefix = "settlement.cache")
public record SettlementCacheProperties(
	@DefaultValue("24h") Duration dailyTtl
) {

	public SettlementCacheProperties {
		if (dailyTtl == null || dailyTtl.isZero() || dailyTtl.isNegative()) {
			throw new IllegalArgumentException("settlement.cache.daily-ttl은 0보다 큰 Duration이어야 합니다.");
		}
	}
}
