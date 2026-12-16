package com.paylink.paylink.pricing.controller;

import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.pricing.dto.PricingDtos.AgentCommissionResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.AwardCommissionRequest;
import com.paylink.paylink.pricing.dto.PricingDtos.CommissionRuleResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.FeeRuleResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.PromotionRequest;
import com.paylink.paylink.pricing.dto.PricingDtos.PromotionResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.UpdateCommissionRuleRequest;
import com.paylink.paylink.pricing.dto.PricingDtos.UpdateFeeRuleRequest;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.service.CommissionService;
import com.paylink.paylink.pricing.service.FeeService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Admin endpoints to configure fee rules, promotions, and agent commission rules without redeployment (FR-25).
 */
@RestController
@RequestMapping("/api/admin/pricing")
@PreAuthorize("hasRole('ADMIN')")
public class AdminPricingController {

	private final FeeService feeService;
	private final CommissionService commissionService;
	private final CurrentActorProvider currentActorProvider;

	public AdminPricingController(
			FeeService feeService,
			CommissionService commissionService,
			CurrentActorProvider currentActorProvider
	) {
		this.feeService = feeService;
		this.commissionService = commissionService;
		this.currentActorProvider = currentActorProvider;
	}

	@GetMapping("/fee-rules")
	public ResponseEntity<List<FeeRuleResponse>> listFeeRules() {
		return ResponseEntity.ok(feeService.listFeeRules());
	}

	@PutMapping("/fee-rules/{category}")
	public ResponseEntity<FeeRuleResponse> updateFeeRule(
			@PathVariable ServiceCategory category,
			@Valid @RequestBody UpdateFeeRuleRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(feeService.updateFeeRule(category, request, adminId));
	}

	@GetMapping("/promotions")
	public ResponseEntity<List<PromotionResponse>> listPromotions() {
		return ResponseEntity.ok(feeService.listPromotions());
	}

	@PostMapping("/promotions")
	public ResponseEntity<PromotionResponse> createPromotion(@Valid @RequestBody PromotionRequest request) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.status(HttpStatus.CREATED).body(feeService.createPromotion(request, adminId));
	}

	@PutMapping("/promotions/{promotionId}")
	public ResponseEntity<PromotionResponse> updatePromotion(
			@PathVariable UUID promotionId,
			@Valid @RequestBody PromotionRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(feeService.updatePromotion(promotionId, request, adminId));
	}

	@GetMapping("/commission-rule")
	public ResponseEntity<CommissionRuleResponse> getCommissionRule() {
		return ResponseEntity.ok(commissionService.getDefaultCommissionRule());
	}

	@PutMapping("/commission-rule")
	public ResponseEntity<CommissionRuleResponse> updateCommissionRule(
			@Valid @RequestBody UpdateCommissionRuleRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(commissionService.updateDefaultCommissionRule(request, adminId));
	}

	@PostMapping("/commissions/award")
	public ResponseEntity<AgentCommissionResponse> awardCommission(
			@RequestHeader("Idempotency-Key") String idempotencyKey,
			@Valid @RequestBody AwardCommissionRequest request
	) {
		return ResponseEntity.ok(commissionService.processCommission(
				request.agentUserId(),
				request.referenceId(),
				request.serviceCategory(),
				request.collectedFee(),
				request.settlementStatus(),
				idempotencyKey
		));
	}
}
