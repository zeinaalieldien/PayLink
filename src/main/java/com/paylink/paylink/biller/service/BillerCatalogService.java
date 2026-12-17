package com.paylink.paylink.biller.service;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.biller.dto.BillerDtos.BillerResponse;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceFieldRequest;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceFieldResponse;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceRequest;
import com.paylink.paylink.biller.dto.BillerDtos.BillerServiceResponse;
import com.paylink.paylink.biller.dto.BillerDtos.CreateBillerRequest;
import com.paylink.paylink.biller.dto.BillerDtos.PaymentEligibilityResponse;
import com.paylink.paylink.biller.dto.BillerDtos.UpdateBillerRequest;
import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.entity.BillerServiceField;
import com.paylink.paylink.biller.entity.BillerServiceOffering;
import com.paylink.paylink.biller.exception.BillerOrServiceDisabledException;
import com.paylink.paylink.biller.exception.DuplicateBillerCodeException;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.biller.repository.BillerServiceFieldRepository;
import com.paylink.paylink.biller.repository.BillerServiceOfferingRepository;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Manages billers, their services, required customer input fields, and pre-payment eligibility validation (FR-6, FR-7).
 */
@Service
public class BillerCatalogService {

	private final BillerRepository billerRepository;
	private final BillerServiceOfferingRepository serviceRepository;
	private final BillerServiceFieldRepository fieldRepository;
	private final AuditService auditService;

	public BillerCatalogService(
			BillerRepository billerRepository,
			BillerServiceOfferingRepository serviceRepository,
			BillerServiceFieldRepository fieldRepository,
			AuditService auditService
	) {
		this.billerRepository = billerRepository;
		this.serviceRepository = serviceRepository;
		this.fieldRepository = fieldRepository;
		this.auditService = auditService;
	}

	@Transactional
	public BillerResponse createBiller(CreateBillerRequest request, UUID adminUserId) {
		String normalizedCode = normalizeCode(request.code(), "Biller code");
		if (billerRepository.existsByCodeIgnoreCase(normalizedCode)) {
			throw new DuplicateBillerCodeException("Biller code already exists: " + normalizedCode);
		}

		Biller biller = new Biller();
		biller.setCode(normalizedCode);
		biller.setName(request.name().trim());
		biller.setDescription(trimToNull(request.description()));
		biller.setActive(request.active() == null || request.active());

		if (request.services() != null) {
			Set<String> seenServiceCodes = new HashSet<>();
			for (BillerServiceRequest serviceReq : request.services()) {
				String normalizedServiceCode = normalizeCode(serviceReq.serviceCode(), "Service code");
				if (!seenServiceCodes.add(normalizedServiceCode)) {
					throw new InvalidOperationException("Duplicate service code in request: " + normalizedServiceCode);
				}
				biller.addService(buildServiceOffering(serviceReq, normalizedServiceCode));
			}
		}

		Biller saved = billerRepository.saveAndFlush(biller);
		auditService.record(
				adminUserId,
				"BILLER_CREATED",
				"BILLER",
				saved.getBillerId().toString(),
				"Created biller code=" + saved.getCode() + ", active=" + saved.isActive()
		);
		return toBillerResponse(saved, false);
	}

	@Transactional
	public BillerResponse updateBiller(UUID billerId, UpdateBillerRequest request, UUID adminUserId) {
		Biller biller = findBillerOrThrow(billerId);
		String normalizedCode = normalizeCode(request.code(), "Biller code");

		billerRepository.findByCodeIgnoreCase(normalizedCode)
				.filter(existing -> !existing.getBillerId().equals(billerId))
				.ifPresent(existing -> {
					throw new DuplicateBillerCodeException("Biller code already exists: " + normalizedCode);
				});

		biller.setCode(normalizedCode);
		biller.setName(request.name().trim());
		biller.setDescription(trimToNull(request.description()));
		biller.setActive(request.active());

		Biller saved = billerRepository.saveAndFlush(biller);
		auditService.record(
				adminUserId,
				"BILLER_UPDATED",
				"BILLER",
				saved.getBillerId().toString(),
				"Updated biller code=" + saved.getCode() + ", active=" + saved.isActive()
		);
		return toBillerResponse(saved, false);
	}

	@Transactional
	public BillerResponse setBillerActive(UUID billerId, boolean active, UUID adminUserId) {
		Biller biller = findBillerOrThrow(billerId);
		biller.setActive(active);
		Biller saved = billerRepository.saveAndFlush(biller);

		auditService.record(
				adminUserId,
				active ? "BILLER_ENABLED" : "BILLER_DISABLED",
				"BILLER",
				saved.getBillerId().toString(),
				"Set active=" + active + " for biller " + saved.getCode()
		);
		return toBillerResponse(saved, false);
	}

	@Transactional
	public BillerServiceResponse addService(UUID billerId, BillerServiceRequest request, UUID adminUserId) {
		Biller biller = findBillerOrThrow(billerId);
		String normalizedServiceCode = normalizeCode(request.serviceCode(), "Service code");

		if (serviceRepository.existsByBiller_BillerIdAndServiceCodeIgnoreCase(billerId, normalizedServiceCode)) {
			throw new InvalidOperationException(
					"Service code '" + normalizedServiceCode + "' already exists for biller " + biller.getCode()
			);
		}

		BillerServiceOffering service = buildServiceOffering(request, normalizedServiceCode);
		service.setBiller(biller);
		BillerServiceOffering saved = serviceRepository.saveAndFlush(service);

		auditService.record(
				adminUserId,
				"BILLER_SERVICE_CREATED",
				"BILLER_SERVICE",
				saved.getServiceId().toString(),
				"Added service " + saved.getServiceCode() + " to biller " + biller.getCode()
		);
		return toServiceResponse(saved);
	}

	@Transactional
	public BillerServiceResponse updateService(
			UUID billerId,
			UUID serviceId,
			BillerServiceRequest request,
			UUID adminUserId
	) {
		BillerServiceOffering service = findServiceOrThrow(billerId, serviceId);
		String normalizedServiceCode = normalizeCode(request.serviceCode(), "Service code");

		if (!service.getServiceCode().equalsIgnoreCase(normalizedServiceCode)
				&& serviceRepository.existsByBiller_BillerIdAndServiceCodeIgnoreCase(billerId, normalizedServiceCode)) {
			throw new InvalidOperationException("Service code already exists for this biller: " + normalizedServiceCode);
		}

		validateAmounts(request.minAmount(), request.maxAmount());
		service.setServiceCode(normalizedServiceCode);
		service.setName(request.name().trim());
		service.setDescription(trimToNull(request.description()));
		service.setServiceCategory(request.serviceCategory());
		service.setMinAmount(normalizeMoney(request.minAmount()));
		service.setMaxAmount(normalizeMoney(request.maxAmount()));
		if (request.active() != null) {
			service.setActive(request.active());
		}

		service.getRequiredFields().clear();
		serviceRepository.flush();
		attachFields(service, request.requiredFields());

		BillerServiceOffering saved = serviceRepository.saveAndFlush(service);
		auditService.record(
				adminUserId,
				"BILLER_SERVICE_UPDATED",
				"BILLER_SERVICE",
				saved.getServiceId().toString(),
				"Updated service " + saved.getServiceCode() + ", active=" + saved.isActive()
		);
		return toServiceResponse(saved);
	}

	@Transactional
	public BillerServiceResponse setServiceActive(UUID billerId, UUID serviceId, boolean active, UUID adminUserId) {
		BillerServiceOffering service = findServiceOrThrow(billerId, serviceId);
		service.setActive(active);
		BillerServiceOffering saved = serviceRepository.saveAndFlush(service);

		auditService.record(
				adminUserId,
				active ? "BILLER_SERVICE_ENABLED" : "BILLER_SERVICE_DISABLED",
				"BILLER_SERVICE",
				saved.getServiceId().toString(),
				"Set active=" + active + " for service " + saved.getServiceCode()
		);
		return toServiceResponse(saved);
	}

	@Transactional(readOnly = true)
	public List<BillerResponse> listAllBillers() {
		return billerRepository.findAllByOrderByNameAsc().stream()
				.map(biller -> toBillerResponse(biller, false))
				.toList();
	}

	@Transactional(readOnly = true)
	public List<BillerResponse> listActiveBillers() {
		return billerRepository.findByActiveTrueOrderByNameAsc().stream()
				.map(biller -> toBillerResponse(biller, true))
				.toList();
	}

	@Transactional(readOnly = true)
	public BillerResponse getBiller(UUID billerId, boolean activeOnly) {
		Biller biller = findBillerOrThrow(billerId);
		if (activeOnly && !biller.isActive()) {
			throw new BillerOrServiceDisabledException("Biller is disabled: " + biller.getCode());
		}
		return toBillerResponse(biller, activeOnly);
	}

	@Transactional(readOnly = true)
	public List<BillerServiceResponse> listServicesForBiller(UUID billerId, boolean activeOnly) {
		Biller biller = findBillerOrThrow(billerId);
		if (activeOnly && !biller.isActive()) {
			throw new BillerOrServiceDisabledException("Biller is disabled: " + biller.getCode());
		}
		List<BillerServiceOffering> services = activeOnly
				? serviceRepository.findByBiller_BillerIdAndActiveTrueOrderByNameAsc(billerId)
				: serviceRepository.findByBiller_BillerIdOrderByNameAsc(billerId);
		return services.stream()
				.map(this::toServiceResponse)
				.toList();
	}

	@Transactional(readOnly = true)
	public List<BillerServiceFieldResponse> getServiceFields(UUID billerId, UUID serviceId, boolean activeOnly) {
		BillerServiceOffering service = findServiceOrThrow(billerId, serviceId);
		if (activeOnly) {
			requireActiveBillerAndService(service);
		}
		return fieldRepository.findByBillerService_ServiceIdOrderByDisplayOrderAscFieldKeyAsc(serviceId).stream()
				.map(this::toFieldResponse)
				.toList();
	}

	/**
	 * Validates that a customer can initiate a payment through the given biller and service,
	 * rejecting disabled billers/services, out-of-bounds amounts, and missing/invalid required fields.
	 */
	@Transactional(readOnly = true)
	public PaymentEligibilityResponse validateServiceForPayment(
			UUID billerId,
			UUID serviceId,
			BigDecimal amount,
			Map<String, String> customerInputs
	) {
		BillerServiceOffering service = findServiceOrThrow(billerId, serviceId);
		requireActiveBillerAndService(service);

		if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
			throw new InvalidOperationException("Payment amount must be positive");
		}
		BigDecimal normalizedAmount = normalizeMoney(amount);
		if (normalizedAmount.compareTo(service.getMinAmount()) < 0) {
			throw new InvalidOperationException(
					"Payment amount must be at least " + service.getMinAmount() + " EGP for service " + service.getServiceCode()
			);
		}
		if (normalizedAmount.compareTo(service.getMaxAmount()) > 0) {
			throw new InvalidOperationException(
					"Payment amount cannot exceed " + service.getMaxAmount() + " EGP for service " + service.getServiceCode()
			);
		}

		validateCustomerInputs(service.getRequiredFields(), customerInputs);

		Biller biller = service.getBiller();
		return new PaymentEligibilityResponse(
				biller.getBillerId(),
				biller.getCode(),
				service.getServiceId(),
				service.getServiceCode(),
				service.getServiceCategory(),
				service.getMinAmount(),
				service.getMaxAmount(),
				true
		);
	}

	private void requireActiveBillerAndService(BillerServiceOffering service) {
		Biller biller = service.getBiller();
		if (!biller.isActive()) {
			throw new BillerOrServiceDisabledException("Biller '" + biller.getCode() + "' is currently disabled");
		}
		if (!service.isActive()) {
			throw new BillerOrServiceDisabledException(
					"Service '" + service.getServiceCode() + "' is currently disabled"
			);
		}
	}

	private void validateCustomerInputs(List<BillerServiceField> fields, Map<String, String> customerInputs) {
		Map<String, String> provided = customerInputs != null ? customerInputs : Map.of();
		for (BillerServiceField field : fields) {
			String value = provided.get(field.getFieldKey());
			boolean missing = value == null || value.isBlank();
			if (field.isRequired() && missing) {
				throw new InvalidOperationException("Missing required input field: " + field.getFieldKey());
			}
			if (!missing && field.getValidationRegex() != null && !field.getValidationRegex().isBlank()) {
				if (!Pattern.matches(field.getValidationRegex(), value.trim())) {
					throw new InvalidOperationException("Invalid format for field: " + field.getFieldKey());
				}
			}
		}
	}

	private BillerServiceOffering buildServiceOffering(BillerServiceRequest request, String normalizedServiceCode) {
		validateAmounts(request.minAmount(), request.maxAmount());
		BillerServiceOffering service = new BillerServiceOffering();
		service.setServiceCode(normalizedServiceCode);
		service.setName(request.name().trim());
		service.setDescription(trimToNull(request.description()));
		service.setServiceCategory(request.serviceCategory());
		service.setMinAmount(normalizeMoney(request.minAmount()));
		service.setMaxAmount(normalizeMoney(request.maxAmount()));
		service.setActive(request.active() == null || request.active());
		attachFields(service, request.requiredFields());
		return service;
	}

	private void attachFields(BillerServiceOffering service, List<BillerServiceFieldRequest> fieldRequests) {
		if (fieldRequests == null || fieldRequests.isEmpty()) {
			return;
		}
		Set<String> seenKeys = new HashSet<>();
		int defaultOrder = 1;
		for (BillerServiceFieldRequest fieldReq : fieldRequests) {
			String fieldKey = fieldReq.fieldKey().trim();
			if (!seenKeys.add(fieldKey.toLowerCase())) {
				throw new InvalidOperationException("Duplicate input field key: " + fieldKey);
			}
			String regex = trimToNull(fieldReq.validationRegex());
			if (regex != null) {
				validateRegex(regex, fieldKey);
			}
			BillerServiceField field = new BillerServiceField();
			field.setFieldKey(fieldKey);
			field.setLabel(fieldReq.label().trim());
			field.setFieldType(fieldReq.fieldType().trim().toUpperCase());
			field.setRequired(fieldReq.required() == null || fieldReq.required());
			field.setValidationRegex(regex);
			field.setDisplayOrder(fieldReq.displayOrder() != null ? fieldReq.displayOrder() : defaultOrder++);
			service.addField(field);
		}
	}

	private void validateAmounts(BigDecimal minAmount, BigDecimal maxAmount) {
		if (minAmount == null || maxAmount == null) {
			throw new InvalidOperationException("Minimum and maximum amounts are required");
		}
		if (minAmount.compareTo(BigDecimal.ZERO) <= 0 || maxAmount.compareTo(BigDecimal.ZERO) <= 0) {
			throw new InvalidOperationException("Minimum and maximum amounts must be positive");
		}
		if (minAmount.compareTo(maxAmount) > 0) {
			throw new InvalidOperationException("Minimum amount cannot exceed maximum amount");
		}
	}

	private void validateRegex(String regex, String fieldKey) {
		try {
			Pattern.compile(regex);
		} catch (PatternSyntaxException ex) {
			throw new InvalidOperationException("Invalid validation regex for field '" + fieldKey + "'");
		}
	}

	private Biller findBillerOrThrow(UUID billerId) {
		return billerRepository.findById(billerId)
				.orElseThrow(() -> new ResourceNotFoundException("Biller not found: " + billerId));
	}

	private BillerServiceOffering findServiceOrThrow(UUID billerId, UUID serviceId) {
		return serviceRepository.findByServiceIdAndBiller_BillerId(serviceId, billerId)
				.orElseThrow(() -> new ResourceNotFoundException(
						"Service not found: " + serviceId + " for biller: " + billerId
				));
	}

	private String normalizeCode(String value, String label) {
		if (value == null || value.isBlank()) {
			throw new InvalidOperationException(label + " is required");
		}
		return value.trim().toUpperCase();
	}

	private String trimToNull(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		return value.trim();
	}

	private BigDecimal normalizeMoney(BigDecimal amount) {
		return amount.setScale(2, RoundingMode.HALF_UP);
	}

	private BillerResponse toBillerResponse(Biller biller, boolean activeServicesOnly) {
		List<BillerServiceResponse> serviceResponses = biller.getServices().stream()
				.filter(s -> !activeServicesOnly || s.isActive())
				.map(this::toServiceResponse)
				.toList();
		return new BillerResponse(
				biller.getBillerId(),
				biller.getCode(),
				biller.getName(),
				biller.getDescription(),
				biller.isActive(),
				biller.getCreatedAt(),
				biller.getUpdatedAt(),
				serviceResponses
		);
	}

	private BillerServiceResponse toServiceResponse(BillerServiceOffering service) {
		List<BillerServiceFieldResponse> fieldResponses = service.getRequiredFields().stream()
				.map(this::toFieldResponse)
				.toList();
		return new BillerServiceResponse(
				service.getServiceId(),
				service.getBiller().getBillerId(),
				service.getServiceCode(),
				service.getName(),
				service.getDescription(),
				service.getServiceCategory(),
				service.getMinAmount(),
				service.getMaxAmount(),
				service.isActive(),
				fieldResponses
		);
	}

	private BillerServiceFieldResponse toFieldResponse(BillerServiceField field) {
		return new BillerServiceFieldResponse(
				field.getFieldId(),
				field.getFieldKey(),
				field.getLabel(),
				field.getFieldType(),
				field.isRequired(),
				field.getValidationRegex(),
				field.getDisplayOrder()
		);
	}
}
