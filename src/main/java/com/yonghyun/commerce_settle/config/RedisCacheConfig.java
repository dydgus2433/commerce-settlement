package com.yonghyun.commerce_settle.config;

import com.yonghyun.commerce_settle.dto.DailySettlementResponse;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Redis 캐시 매니저 및 직렬화·키 규칙·TTL 설정.
 *
 * <p>{@code spring.cache.type=redis}(예: {@code redis} 프로필)일 때만 활성화되어
 * 로컬·테스트 기본 프로필에서 외부 Redis 서버 없이도 애플리케이션과 테스트가 안정적으로 기동되도록 분리한다.
 */
@Configuration
@ConditionalOnProperty(name = "spring.cache.type", havingValue = "redis")
public class RedisCacheConfig {

	@Bean
	public RedisCacheManager redisCacheManager(
		RedisConnectionFactory connectionFactory,
		SettlementCacheProperties cacheProperties
	) {
		Duration dailyTtl = cacheProperties.dailyTtl();
		return RedisCacheManager.builder(connectionFactory)
			.cacheDefaults(defaultRedisCacheConfiguration(dailyTtl))
			.withCacheConfiguration(
				CacheConfig.DAILY_SETTLEMENT_CACHE,
				dailySettlementCacheConfiguration(dailyTtl)
			)
			.build();
	}

	/**
	 * 기본 Redis 캐시 설정: 단일 콜론 prefix({@code cacheName:key}), null 캐싱 금지, JSON 직렬화, 외부화된 TTL.
	 */
	public static RedisCacheConfiguration defaultRedisCacheConfiguration(Duration ttl) {
		return RedisCacheConfiguration.defaultCacheConfig()
			.entryTtl(ttl)
			.disableCachingNullValues()
			.computePrefixWith(cacheName -> cacheName + ":")
			.serializeKeysWith(RedisSerializationContext.SerializationPair.fromSerializer(RedisSerializer.string()))
			.serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(RedisSerializer.json()));
	}

	/**
	 * 일 정산 캐시({@code settlement:daily:{date}}) 전용 설정.
	 *
	 * <p>Java {@code record}({@link DailySettlementResponse})를 타입 안전하게 JSON으로 직렬화·역직렬화하기 위해
	 * Jackson 3 기반 {@link JacksonJsonRedisSerializer}를 사용한다.
	 * {@code computePrefixWith(cacheName -> cacheName + ":")}로 기본 {@code ::} 대신
	 * {@code settlement:daily:2026-11-28} 형식의 깔끔한 키를 생성한다.
	 */
	public static RedisCacheConfiguration dailySettlementCacheConfiguration(Duration ttl) {
		JsonMapper jsonMapper = JsonMapper.builder().build();
		JacksonJsonRedisSerializer<DailySettlementResponse> valueSerializer =
			new JacksonJsonRedisSerializer<>(jsonMapper, DailySettlementResponse.class);

		return defaultRedisCacheConfiguration(ttl)
			.serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(valueSerializer));
	}
}
