package com.yonghyun.commerce_settle.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;

/**
 * Redis 연결 실패·타임아웃 등 캐시 계층 장애 시 예외를 전파하지 않고
 * 경고 로그를 남긴 뒤 DB 조회/비즈니스 로직으로 안전하게 폴백하는 {@link CacheErrorHandler}.
 */
@Slf4j
public class GracefulCacheErrorHandler implements CacheErrorHandler {

	@Override
	public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
		log.warn(
			"캐시 조회 실패(DB 폴백 진행) - cache={}, key={}, cause={}",
			cacheName(cache),
			key,
			exception.getMessage(),
			exception
		);
	}

	@Override
	public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
		log.warn(
			"캐시 저장 실패(응답은 정상 반환) - cache={}, key={}, cause={}",
			cacheName(cache),
			key,
			exception.getMessage(),
			exception
		);
	}

	@Override
	public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
		log.warn(
			"캐시 무효화 실패(작업 계속 진행, TTL로 최종 정합성 보완) - cache={}, key={}, cause={}",
			cacheName(cache),
			key,
			exception.getMessage(),
			exception
		);
	}

	@Override
	public void handleCacheClearError(RuntimeException exception, Cache cache) {
		log.warn(
			"캐시 전체 비우기 실패(작업 계속 진행) - cache={}, cause={}",
			cacheName(cache),
			exception.getMessage(),
			exception
		);
	}

	private static String cacheName(Cache cache) {
		return cache != null ? cache.getName() : "unknown";
	}
}
