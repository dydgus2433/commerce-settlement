package com.yonghyun.commerce_settle.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Cache 전역 설정.
 *
 * <p>기본 프로필({@code spring.cache.type=simple})에서는 외부 Redis 없이 인메모리 캐시로 기동하며,
 * {@code redis} 프로필({@code spring.cache.type=redis})에서는 {@link RedisCacheConfig}가
 * {@code RedisCacheManager}를 구성한다.
 * 어떤 캐시 구현체를 쓰더라도 {@link GracefulCacheErrorHandler}를 통해 캐시 장애가
 * 정산 조회/배치 API 실패로 전파되지 않도록 보호한다.
 */
@Configuration
@EnableCaching
@EnableConfigurationProperties(SettlementCacheProperties.class)
public class CacheConfig implements CachingConfigurer {

	public static final String DAILY_SETTLEMENT_CACHE = "settlement:daily";

	@Override
	public CacheErrorHandler errorHandler() {
		return new GracefulCacheErrorHandler();
	}
}
