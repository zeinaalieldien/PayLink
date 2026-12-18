package com.paylink.paylink.biller.controller;

import com.paylink.paylink.biller.dto.BillerDtos.BillerResponse;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceFieldResponse;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceResponse;
import com.paylink.paylink.biller.dto.BillerDtos.PaymentEligibilityResponse;
import com.paylink.paylink.biller.dto.BillerDtos.ValidatePaymentEligibilityRequest;
import com.paylink.paylink.biller.service.BillerCatalogService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Customer and agent catalog endpoints for browsing active billers, services, required fields,
 * and validating payment eligibility (FR-7).
 */
@RestController
@RequestMapping("/api/billers")
@PreAuthorize("isAuthenticated()")
public class BillerCatalogController {

	private final BillerCatalogService billerCatalogService;

	public BillerCatalogController(BillerCatalogService billerCatalogService) {
		this.billerCatalogService = billerCatalogService;
	}

	@GetMapping
	public ResponseEntity<List<BillerResponse>> listActiveBillers() {
		return ResponseEntity.ok(billerCatalogService.listActiveBillers());
	}

	@GetMapping("/{billerId}")
	public ResponseEntity<BillerResponse> getActiveBiller(@PathVariable UUID billerId) {
		return ResponseEntity.ok(billerCatalogService.getBiller(billerId, true));
	}

	@GetMapping("/{billerId}/services")
	public ResponseEntity<List<BillerServiceResponse>> listActiveServices(@PathVariable UUID billerId) {
		return ResponseEntity.ok(billerCatalogService.listServicesForBiller(billerId, true));
	}

	@GetMapping("/{billerId}/services/{serviceId}/fields")
	public ResponseEntity<List<BillerServiceFieldResponse>> getRequiredFields(
			@PathVariable UUID billerId,
			@PathVariable UUID serviceId
	) {
		return ResponseEntity.ok(billerCatalogService.getServiceFields(billerId, serviceId, true));
	}

	@PostMapping("/{billerId}/services/{serviceId}/validate")
	public ResponseEntity<PaymentEligibilityResponse> validateServiceForPayment(
			@PathVariable UUID billerId,
			@PathVariable UUID serviceId,
			@Valid @RequestBody ValidatePaymentEligibilityRequest request
	) {
		return ResponseEntity.ok(billerCatalogService.validateServiceForPayment(
				billerId, serviceId, request.amount(), request.inputs()
		));
	}
}
