package com.paylink.paylink.pricing.controller;

import com.paylink.paylink.common.security.CurrentActorProvider;
import com.paylink.paylink.pricing.dto.PricingDtos.AgentCommissionResponse;
import com.paylink.paylink.pricing.service.CommissionService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Agent commission history endpoint (FR-16).
 */
@RestController
@RequestMapping("/api/agents/commissions")
@PreAuthorize("hasRole('AGENT')")
public class CommissionController {

	private final CommissionService commissionService;
	private final CurrentActorProvider currentActorProvider;

	public CommissionController(CommissionService commissionService, CurrentActorProvider currentActorProvider) {
		this.commissionService = commissionService;
		this.currentActorProvider = currentActorProvider;
	}

	@GetMapping
	public ResponseEntity<List<AgentCommissionResponse>> getMyCommissions() {
		UUID agentId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(commissionService.getAgentCommissions(agentId));
	}
}
