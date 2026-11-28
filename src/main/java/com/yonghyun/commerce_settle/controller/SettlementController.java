package com.yonghyun.commerce_settle.controller;

import com.yonghyun.commerce_settle.dto.DailySettlementResponse;
import com.yonghyun.commerce_settle.service.DailySettlementService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settlements")
@RequiredArgsConstructor
public class SettlementController {

	private final DailySettlementService dailySettlementService;

	@GetMapping("/daily")
	public ResponseEntity<DailySettlementResponse> getDailySettlement(
		@RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
	) {
		return ResponseEntity.ok(dailySettlementService.getDailySettlement(date));
	}
}
