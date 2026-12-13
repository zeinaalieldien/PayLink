package com.paylink.paylink.pricing.controller;

import com.paylink.paylink.pricing.dto.PricingDtos.FeeQuoteResponse;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.service.FeeService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * Fee preview endpoint allowing customers and agents to view fees and total amounts before payment (FR-8).
 */
@RestController
@RequestMapping("/api/fees")
public class FeeController {

	private final FeeService feeService;

	public FeeController(FeeService feeService) {
		this.feeService = feeService;
	}

	@GetMapping("/preview")
	@PreAuthorize("isAuthenticated()")
	public ResponseEntity<FeeQuoteResponse> previewFee(
			@RequestParam ServiceCategory serviceCategory,
			@RequestParam BigDecimal amount,
			@RequestParam(required = false) String promoCode
	) {
		return ResponseEntity.ok(feeService.calculateFee(serviceCategory, amount, promoCode));
	}
}
