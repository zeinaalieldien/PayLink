package com.paylink.paylink.biller;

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
import com.paylink.paylink.biller.service.BillerCatalogService;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BillerCatalogServiceTest {

	@Mock
	private BillerRepository billerRepository;
	@Mock
	private BillerServiceOfferingRepository serviceRepository;
	@Mock
	private BillerServiceFieldRepository fieldRepository;
	@Mock
	private AuditService auditService;

	private BillerCatalogService billerCatalogService;
	private UUID adminId;

	@BeforeEach
	void setUp() {
		billerCatalogService = new BillerCatalogService(
				billerRepository, serviceRepository, fieldRepository, auditService
		);
		adminId = UUID.randomUUID();
	}

	@Test
	void createsBillerWithServiceAndRequiredFields() {
		CreateBillerRequest request = new CreateBillerRequest(
				"electroco",
				"ElectroCo",
				"Electricity utility provider",
				true,
				List.of(new BillerServiceRequest(
						"electricity_bill",
						"Electricity Bill",
						"Pay utility bill",
						ServiceCategory.ELECTRICITY,
						new BigDecimal("10.00"),
						new BigDecimal("5000.00"),
						true,
						List.of(new BillerServiceFieldRequest(
								"meterNumber",
								"Meter Number",
								"text",
								true,
								"^[0-9]{8,14}$",
								1
						))
				))
		);

		when(billerRepository.existsByCodeIgnoreCase("ELECTROCO")).thenReturn(false);
		when(billerRepository.saveAndFlush(any(Biller.class))).thenAnswer(inv -> {
			Biller b = inv.getArgument(0);
			b.setBillerId(UUID.randomUUID());
			for (BillerServiceOffering s : b.getServices()) {
				s.setServiceId(UUID.randomUUID());
				for (BillerServiceField f : s.getRequiredFields()) {
					f.setFieldId(UUID.randomUUID());
				}
			}
			return b;
		});

		BillerResponse response = billerCatalogService.createBiller(request, adminId);

		assertThat(response.code()).isEqualTo("ELECTROCO");
		assertThat(response.name()).isEqualTo("ElectroCo");
		assertThat(response.active()).isTrue();
		assertThat(response.services()).hasSize(1);
		assertThat(response.services().get(0).serviceCode()).isEqualTo("ELECTRICITY_BILL");
		assertThat(response.services().get(0).minAmount()).isEqualByComparingTo("10.00");
		assertThat(response.services().get(0).maxAmount()).isEqualByComparingTo("5000.00");
		assertThat(response.services().get(0).requiredFields()).hasSize(1);
		assertThat(response.services().get(0).requiredFields().get(0).fieldKey()).isEqualTo("meterNumber");

		verify(auditService).record(eq(adminId), eq("BILLER_CREATED"), eq("BILLER"), any(), any());
	}

	@Test
	void rejectsDuplicateBillerCodeOnCreateAndUpdate() {
		CreateBillerRequest createReq = new CreateBillerRequest("ELECTROCO", "ElectroCo", null, true, List.of());
		when(billerRepository.existsByCodeIgnoreCase("ELECTROCO")).thenReturn(true);

		assertThatThrownBy(() -> billerCatalogService.createBiller(createReq, adminId))
				.isInstanceOf(DuplicateBillerCodeException.class)
				.hasMessageContaining("ELECTROCO");

		UUID billerId = UUID.randomUUID();
		Biller existingBiller = biller(billerId, "AQUACO", "AquaCo", true);
		Biller otherBiller = biller(UUID.randomUUID(), "ELECTROCO", "ElectroCo", true);
		when(billerRepository.findById(billerId)).thenReturn(Optional.of(existingBiller));
		when(billerRepository.findByCodeIgnoreCase("ELECTROCO")).thenReturn(Optional.of(otherBiller));

		UpdateBillerRequest updateReq = new UpdateBillerRequest("electroco", "AquaCo Updated", "Water", true);
		assertThatThrownBy(() -> billerCatalogService.updateBiller(billerId, updateReq, adminId))
				.isInstanceOf(DuplicateBillerCodeException.class);
	}

	@Test
	void updatesAndDisablesBiller() {
		UUID billerId = UUID.randomUUID();
		Biller biller = biller(billerId, "AQUACO", "AquaCo", true);

		when(billerRepository.findById(billerId)).thenReturn(Optional.of(biller));
		when(billerRepository.findByCodeIgnoreCase("AQUACO")).thenReturn(Optional.of(biller));
		when(billerRepository.saveAndFlush(any(Biller.class))).thenAnswer(inv -> inv.getArgument(0));

		BillerResponse updated = billerCatalogService.updateBiller(
				billerId,
				new UpdateBillerRequest("aquaco", "AquaCo National", "National water", true),
				adminId
		);
		assertThat(updated.name()).isEqualTo("AquaCo National");

		BillerResponse disabled = billerCatalogService.setBillerActive(billerId, false, adminId);
		assertThat(disabled.active()).isFalse();
	}

	@Test
	void retrievesActiveBillersServicesAndFields() {
		UUID billerId = UUID.randomUUID();
		UUID activeServiceId = UUID.randomUUID();
		Biller biller = biller(billerId, "TOPUPNET", "TopUpNet", true);

		BillerServiceOffering activeSvc = service(activeServiceId, biller, "MOBILE_TOPUP", ServiceCategory.MOBILE,
				"5.00", "1000.00", true);
		BillerServiceField field = field(UUID.randomUUID(), activeSvc, "mobileNumber", true, "^01[0125][0-9]{8}$");
		activeSvc.getRequiredFields().add(field);

		BillerServiceOffering disabledSvc = service(UUID.randomUUID(), biller, "OLD_TOPUP", ServiceCategory.MOBILE,
				"5.00", "500.00", false);

		biller.getServices().addAll(List.of(activeSvc, disabledSvc));

		when(billerRepository.findByActiveTrueOrderByNameAsc()).thenReturn(List.of(biller));
		when(billerRepository.findById(billerId)).thenReturn(Optional.of(biller));
		when(serviceRepository.findByBiller_BillerIdAndActiveTrueOrderByNameAsc(billerId))
				.thenReturn(List.of(activeSvc));
		when(serviceRepository.findByServiceIdAndBiller_BillerId(activeServiceId, billerId))
				.thenReturn(Optional.of(activeSvc));
		when(fieldRepository.findByBillerService_ServiceIdOrderByDisplayOrderAscFieldKeyAsc(activeServiceId))
				.thenReturn(List.of(field));

		List<BillerResponse> activeBillers = billerCatalogService.listActiveBillers();
		assertThat(activeBillers).hasSize(1);
		assertThat(activeBillers.get(0).services()).hasSize(1);
		assertThat(activeBillers.get(0).services().get(0).serviceCode()).isEqualTo("MOBILE_TOPUP");

		List<BillerServiceResponse> services = billerCatalogService.listServicesForBiller(billerId, true);
		assertThat(services).hasSize(1);

		List<BillerServiceFieldResponse> fields = billerCatalogService.getServiceFields(billerId, activeServiceId, true);
		assertThat(fields).hasSize(1);
		assertThat(fields.get(0).fieldKey()).isEqualTo("mobileNumber");
	}

	@Test
	void rejectsInvalidMinMaxAmountsAndInvalidFieldDefinitions() {
		UUID billerId = UUID.randomUUID();
		Biller biller = biller(billerId, "ELECTROCO", "ElectroCo", true);
		when(billerRepository.findById(billerId)).thenReturn(Optional.of(biller));

		BillerServiceRequest invalidAmounts = new BillerServiceRequest(
				"ELEC_PREPAID",
				"Prepaid",
				null,
				ServiceCategory.ELECTRICITY,
				new BigDecimal("500.00"),
				new BigDecimal("100.00"),
				true,
				List.of()
		);

		assertThatThrownBy(() -> billerCatalogService.addService(billerId, invalidAmounts, adminId))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("Minimum amount cannot exceed maximum amount");

		BillerServiceRequest duplicateFields = new BillerServiceRequest(
				"ELEC_PREPAID",
				"Prepaid",
				null,
				ServiceCategory.ELECTRICITY,
				new BigDecimal("10.00"),
				new BigDecimal("1000.00"),
				true,
				List.of(
						new BillerServiceFieldRequest("meterNo", "Meter", "TEXT", true, null, 1),
						new BillerServiceFieldRequest("meterno", "Meter 2", "TEXT", true, null, 2)
				)
		);

		assertThatThrownBy(() -> billerCatalogService.addService(billerId, duplicateFields, adminId))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("Duplicate input field key");

		BillerServiceRequest badRegex = new BillerServiceRequest(
				"ELEC_PREPAID",
				"Prepaid",
				null,
				ServiceCategory.ELECTRICITY,
				new BigDecimal("10.00"),
				new BigDecimal("1000.00"),
				true,
				List.of(new BillerServiceFieldRequest("meterNo", "Meter", "TEXT", true, "[invalid(", 1))
		);

		assertThatThrownBy(() -> billerCatalogService.addService(billerId, badRegex, adminId))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("Invalid validation regex");
	}

	@Test
	void preventsPaymentThroughDisabledBillerOrServiceAndValidatesAmountsAndFields() {
		UUID billerId = UUID.randomUUID();
		UUID serviceId = UUID.randomUUID();
		Biller biller = biller(billerId, "AQUACO", "AquaCo", false);
		BillerServiceOffering svc = service(serviceId, biller, "WATER_BILL", ServiceCategory.WATER,
				"10.00", "5000.00", true);
		svc.getRequiredFields().add(field(UUID.randomUUID(), svc, "subscriberNumber", true, "^[0-9]{6,12}$"));

		when(serviceRepository.findByServiceIdAndBiller_BillerId(serviceId, billerId))
				.thenReturn(Optional.of(svc));

		// Disabled biller
		assertThatThrownBy(() -> billerCatalogService.validateServiceForPayment(
				billerId, serviceId, new BigDecimal("100.00"), Map.of("subscriberNumber", "123456")))
				.isInstanceOf(BillerOrServiceDisabledException.class)
				.hasMessageContaining("AQUACO");

		// Enable biller, disable service
		biller.setActive(true);
		svc.setActive(false);
		assertThatThrownBy(() -> billerCatalogService.validateServiceForPayment(
				billerId, serviceId, new BigDecimal("100.00"), Map.of("subscriberNumber", "123456")))
				.isInstanceOf(BillerOrServiceDisabledException.class)
				.hasMessageContaining("WATER_BILL");

		// Enable service, test min/max bounds and required field validation
		svc.setActive(true);
		assertThatThrownBy(() -> billerCatalogService.validateServiceForPayment(
				billerId, serviceId, new BigDecimal("5.00"), Map.of("subscriberNumber", "123456")))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("at least 10.00");

		assertThatThrownBy(() -> billerCatalogService.validateServiceForPayment(
				billerId, serviceId, new BigDecimal("6000.00"), Map.of("subscriberNumber", "123456")))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("cannot exceed 5000.00");

		assertThatThrownBy(() -> billerCatalogService.validateServiceForPayment(
				billerId, serviceId, new BigDecimal("100.00"), Map.of()))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("Missing required input field");

		assertThatThrownBy(() -> billerCatalogService.validateServiceForPayment(
				billerId, serviceId, new BigDecimal("100.00"), Map.of("subscriberNumber", "ABC")))
				.isInstanceOf(InvalidOperationException.class)
				.hasMessageContaining("Invalid format for field");

		PaymentEligibilityResponse eligible = billerCatalogService.validateServiceForPayment(
				billerId, serviceId, new BigDecimal("100.00"), Map.of("subscriberNumber", "12345678"));
		assertThat(eligible.eligible()).isTrue();
		assertThat(eligible.serviceCategory()).isEqualTo(ServiceCategory.WATER);
	}

	private Biller biller(UUID id, String code, String name, boolean active) {
		Biller b = new Biller();
		b.setBillerId(id);
		b.setCode(code);
		b.setName(name);
		b.setActive(active);
		return b;
	}

	private BillerServiceOffering service(
			UUID id,
			Biller biller,
			String code,
			ServiceCategory category,
			String min,
			String max,
			boolean active
	) {
		BillerServiceOffering s = new BillerServiceOffering();
		s.setServiceId(id);
		s.setBiller(biller);
		s.setServiceCode(code);
		s.setName(code);
		s.setServiceCategory(category);
		s.setMinAmount(new BigDecimal(min));
		s.setMaxAmount(new BigDecimal(max));
		s.setActive(active);
		return s;
	}

	private BillerServiceField field(UUID id, BillerServiceOffering service, String key, boolean required, String regex) {
		BillerServiceField f = new BillerServiceField();
		f.setFieldId(id);
		f.setBillerService(service);
		f.setFieldKey(key);
		f.setLabel(key);
		f.setFieldType("TEXT");
		f.setRequired(required);
		f.setValidationRegex(regex);
		f.setDisplayOrder(1);
		return f;
	}
}
