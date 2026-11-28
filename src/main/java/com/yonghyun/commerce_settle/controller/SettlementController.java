package com.yonghyun.commerce_settle.controller;

import com.yonghyun.commerce_settle.dto.DailySettlementRerunResponse;
import com.yonghyun.commerce_settle.dto.DailySettlementResponse;
import com.yonghyun.commerce_settle.service.DailySettlementBatchService;
import com.yonghyun.commerce_settle.service.DailySettlementQueryService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settlements")
@RequiredArgsConstructor
public class SettlementController {

	private final DailySettlementQueryService dailySettlementQueryService;
	private final DailySettlementBatchService dailySettlementBatchService;

	/**
	 * 일 배치로 저장된 정산 결과({@code daily_settlement_records})를 조회한다.
	 * 미집계 날짜는 404 Not Found를 반환한다.
	 */
	@GetMapping("/daily")
	public ResponseEntity<DailySettlementResponse> getDailySettlement(
		@RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
	) {
		return ResponseEntity.ok(dailySettlementQueryService.getDailySettlement(date));
	}

	/**
	 * 마감된 과거 날짜({@code date < today(Asia/Seoul)})의 일 정산 배치를 수동 재실행한다.
	 */
	@PostMapping("/daily/{date}/rerun")
	public ResponseEntity<DailySettlementRerunResponse> rerunDailySettlement(
		@PathVariable("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
	) {
		return ResponseEntity.ok(dailySettlementBatchService.rerun(date));
	}
}
