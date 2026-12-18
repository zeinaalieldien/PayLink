package com.paylink.paylink.biller.controller;

import com.paylink.paylink.biller.dto.BillerDtos.BillerResponse;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceFieldResponse;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceRequest;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceResponse;
import com.paylink.paylink.biller.dto.BillerDtos.CreateBillerRequest;
import com.paylink.paylink.biller.dto.BillerDtos.StatusUpdateRequest;
import com.paylink.paylink.biller.dto.BillerDtos.UpdateBillerRequest;
import com.paylink.paylink.biller.service.BillerCatalogService;
import com.paylink.paylink.common.security.CurrentActorProvider;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Admin endpoints to create, edit, enable/disable, and inspect all billers and services (FR-6, FR-24).
 */
@RestController
@RequestMapping("/api/admin/billers")
@PreAuthorize("hasRole('ADMIN')")
public class AdminBillerController {

	private final BillerCatalogService billerCatalogService;
	private final CurrentActorProvider currentActorProvider;

	public AdminBillerController(
			BillerCatalogService billerCatalogService,
			CurrentActorProvider currentActorProvider
	) {
		this.billerCatalogService = billerCatalogService;
		this.currentActorProvider = currentActorProvider;
	}

	@GetMapping
	public ResponseEntity<List<BillerResponse>> listAllBillers() {
		return ResponseEntity.ok(billerCatalogService.listAllBillers());
	}

	@GetMapping("/{billerId}")
	public ResponseEntity<BillerResponse> getBiller(@PathVariable UUID billerId) {
		return ResponseEntity.ok(billerCatalogService.getBiller(billerId, false));
	}

	@PostMapping
	public ResponseEntity<BillerResponse> createBiller(@Valid @RequestBody CreateBillerRequest request) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(billerCatalogService.createBiller(request, adminId));
	}

	@PutMapping("/{billerId}")
	public ResponseEntity<BillerResponse> updateBiller(
			@PathVariable UUID billerId,
			@Valid @RequestBody UpdateBillerRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(billerCatalogService.updateBiller(billerId, request, adminId));
	}

	@PatchMapping("/{billerId}/status")
	public ResponseEntity<BillerResponse> updateBillerStatus(
			@PathVariable UUID billerId,
			@Valid @RequestBody StatusUpdateRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(billerCatalogService.setBillerActive(billerId, request.active(), adminId));
	}

	@GetMapping("/{billerId}/services")
	public ResponseEntity<List<BillerServiceResponse>> listAllServices(@PathVariable UUID billerId) {
		return ResponseEntity.ok(billerCatalogService.listServicesForBiller(billerId, false));
	}

	@PostMapping("/{billerId}/services")
	public ResponseEntity<BillerServiceResponse> addService(
			@PathVariable UUID billerId,
			@Valid @RequestBody BillerServiceRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(billerCatalogService.addService(billerId, request, adminId));
	}

	@PutMapping("/{billerId}/services/{serviceId}")
	public ResponseEntity<BillerServiceResponse> updateService(
			@PathVariable UUID billerId,
			@PathVariable UUID serviceId,
			@Valid @RequestBody BillerServiceRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(billerCatalogService.updateService(billerId, serviceId, request, adminId));
	}

	@PatchMapping("/{billerId}/services/{serviceId}/status")
	public ResponseEntity<BillerServiceResponse> updateServiceStatus(
			@PathVariable UUID billerId,
			@PathVariable UUID serviceId,
			@Valid @RequestBody StatusUpdateRequest request
	) {
		UUID adminId = currentActorProvider.requireCurrentActor().userId();
		return ResponseEntity.ok(billerCatalogService.setServiceActive(billerId, serviceId, request.active(), adminId));
	}

	@GetMapping("/{billerId}/services/{serviceId}/fields")
	public ResponseEntity<List<BillerServiceFieldResponse>> getServiceFields(
			@PathVariable UUID billerId,
			@PathVariable UUID serviceId
	) {
		return ResponseEntity.ok(billerCatalogService.getServiceFields(billerId, serviceId, false));
	}
}
