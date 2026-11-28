package com.yonghyun.commerce_settle.batch;

import com.yonghyun.commerce_settle.service.DailySettlementCacheEvictor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 일 정산 저장 트랜잭션이 커밋된 직후({@link TransactionPhase#AFTER_COMMIT}) 해당 날짜의 캐시를 무효화하는 리스너.
 *
 * <p>트랜잭션 커밋 전에 캐시를 지우면 커밋 직전 유입된 조회 요청이 커밋 전 구(stale) 데이터를
 * 다시 캐시에 적재하는 레이스 컨디션이 생길 수 있고, Step 롤백 시 불필요한 무효화가 발생한다.
 * 커밋 이후 무효화해 정합성 경계를 명확히 한다.
 */
@Component
@RequiredArgsConstructor
public class DailySettlementCacheEvictionListener {

	private final DailySettlementCacheEvictor cacheEvictor;

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	public void onDailySettlementPersisted(DailySettlementPersistedEvent event) {
		cacheEvictor.evict(event.settlementDate());
	}
}
