package com.yonghyun.commerce_settle.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.dto.DailySettlementResponse;
import com.yonghyun.commerce_settle.dto.TaxTypeSettlementResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.cache.autoconfigure.CacheAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

/**
 * {@link RedisCacheConfig}의 키 규칙·TTL·null 캐싱 금지·JSON 왕복 직렬화·조건부 빈 등록 단위 테스트.
 */
class RedisCacheConfigTest {

	@Test
	@DisplayName("RedisCacheConfiguration은 이중 콜론(::) 없이 settlement:daily:{date} 키 prefix, 외부 TTL, null 캐싱 금지를 적용한다")
	void dailySettlementCacheConfigurationAppliesKeyPrefixTtlAndNoNullCaching() {
		Duration configuredTtl = Duration.ofHours(24);
		RedisCacheConfiguration config = RedisCacheConfig.dailySettlementCacheConfiguration(configuredTtl);

		String keyPrefix = config.getKeyPrefixFor(CacheConfig.DAILY_SETTLEMENT_CACHE);
		assertThat(keyPrefix).isEqualTo("settlement:daily:");
		assertThat(keyPrefix + "2026-11-28").isEqualTo("settlement:daily:2026-11-28");
		assertThat(keyPrefix).doesNotContain("::");

		assertThat(config.getAllowCacheNullValues()).isFalse();
		assertThat(config.getTtlFunction().getTimeToLive("2026-11-28", null)).isEqualTo(configuredTtl);

		RedisCacheConfiguration customTtlConfig =
			RedisCacheConfig.dailySettlementCacheConfiguration(Duration.ofMinutes(30));
		assertThat(customTtlConfig.getTtlFunction().getTimeToLive("2026-11-28", null))
			.isEqualTo(Duration.ofMinutes(30));
	}

	@Test
	@DisplayName("DailySettlementResponse는 Java 직렬화가 아닌 JSON으로 직렬화되며 LocalDate·LocalDateTime·중첩 과세/면세 DTO가 정확히 왕복 복원된다")
	void dailySettlementResponseJsonSerializationRoundTrip() {
		RedisCacheConfiguration config = RedisCacheConfig.dailySettlementCacheConfiguration(Duration.ofHours(24));
		SerializationPair<String> keyPair = config.getKeySerializationPair();
		SerializationPair<Object> valuePair = config.getValueSerializationPair();

		// 키 직렬화 검증 (UTF-8 문자열)
		String fullKey = config.getKeyPrefixFor(CacheConfig.DAILY_SETTLEMENT_CACHE) + "2026-11-28";
		ByteBuffer serializedKey = keyPair.write(fullKey);
		assertThat(StandardCharsets.UTF_8.decode(serializedKey.duplicate()).toString())
			.isEqualTo("settlement:daily:2026-11-28");
		assertThat(keyPair.read(serializedKey)).isEqualTo("settlement:daily:2026-11-28");

		// 값 직렬화·역직렬화 왕복 검증 (과세·면세 중첩, 환불 음수, LocalDate, LocalDateTime 포함)
		DailySettlementResponse original = new DailySettlementResponse(
			LocalDate.of(2026, 11, 28),
			"Asia/Seoul",
			LocalDateTime.of(2026, 11, 29, 0, 10, 5),
			6L,
			1L,
			170_000L,
			220_000L,
			-50_000L,
			-46_000L,
			-4_000L,
			new TaxTypeSettlementResponse(TaxType.TAXABLE, 6L, 1L, 110_000L, 220_000L, -110_000L, -100_000L, -10_000L),
			new TaxTypeSettlementResponse(TaxType.TAX_FREE, 2L, 0L, 60_000L, 0L, 60_000L, 60_000L, 0L)
		);

		ByteBuffer serializedValue = valuePair.write(original);
		String jsonText = StandardCharsets.UTF_8.decode(serializedValue.duplicate()).toString();

		// Java 직렬화 바이너리가 아닌 ISO-8601 JSON 포맷인지 확인
		assertThat(jsonText)
			.startsWith("{")
			.contains("\"settlementDate\":\"2026-11-28\"")
			.contains("\"aggregatedAt\":\"2026-11-29T00:10:05\"")
			.contains("\"timeZone\":\"Asia/Seoul\"")
			.contains("\"taxType\":\"TAXABLE\"")
			.contains("\"taxType\":\"TAX_FREE\"");

		Object restored = valuePair.read(serializedValue);
		assertThat(restored).isInstanceOf(DailySettlementResponse.class);
		assertThat(restored).isEqualTo(original);
	}

	@Test
	@DisplayName("spring.cache.type=simple 에서는 ConcurrentMapCacheManager만 생성되고, spring.cache.type=redis 에서만 RedisCacheManager 빈이 생성된다")
	void redisCacheManagerBeanIsCreatedOnlyWhenCacheTypeIsRedis() {
		ApplicationContextRunner baseRunner = new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(CacheAutoConfiguration.class))
			.withBean(RedisConnectionFactory.class, () -> mock(RedisConnectionFactory.class))
			.withUserConfiguration(CacheConfig.class, RedisCacheConfig.class);

		baseRunner.withPropertyValues("spring.cache.type=simple", "settlement.cache.daily-ttl=24h")
			.run(context -> {
				assertThat(context).doesNotHaveBean(RedisCacheConfig.class);
				assertThat(context).doesNotHaveBean(RedisCacheManager.class);
				assertThat(context).hasSingleBean(CacheManager.class);
				assertThat(context.getBean(CacheManager.class)).isInstanceOf(ConcurrentMapCacheManager.class);
			});

		baseRunner.withPropertyValues("spring.cache.type=redis", "settlement.cache.daily-ttl=12h")
			.run(context -> {
				assertThat(context).hasSingleBean(RedisCacheConfig.class);
				assertThat(context).hasSingleBean(CacheManager.class);
				assertThat(context).hasSingleBean(RedisCacheManager.class);

				RedisCacheManager manager = context.getBean(RedisCacheManager.class);
				RedisCacheConfiguration dailyConfig =
					manager.getCacheConfigurations().get(CacheConfig.DAILY_SETTLEMENT_CACHE);
				assertThat(dailyConfig).isNotNull();
				assertThat(dailyConfig.getKeyPrefixFor(CacheConfig.DAILY_SETTLEMENT_CACHE))
					.isEqualTo("settlement:daily:");
				assertThat(dailyConfig.getAllowCacheNullValues()).isFalse();
				assertThat(dailyConfig.getTtlFunction().getTimeToLive("2026-11-28", null))
					.isEqualTo(Duration.ofHours(12));
			});
	}

	@Test
	@DisplayName("SettlementCacheProperties는 0 이하의 TTL 설정을 거절한다")
	void settlementCachePropertiesRejectsNonPositiveTtl() {
		assertThatThrownBy(() -> new SettlementCacheProperties(Duration.ZERO))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SettlementCacheProperties(Duration.ofSeconds(-1)))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SettlementCacheProperties(null))
			.isInstanceOf(IllegalArgumentException.class);
	}
}
