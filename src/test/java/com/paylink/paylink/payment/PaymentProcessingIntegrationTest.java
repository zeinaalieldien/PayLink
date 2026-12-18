package com.paylink.paylink.payment;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.entity.BillerServiceOffering;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.payment.gateway.BillerIntegrationGateway;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.security.JwtService;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.entity.WalletType;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class PaymentProcessingIntegrationTest {

	@Autowired
	private WebApplicationContext context;
	@Autowired
	private ObjectMapper objectMapper;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private BillerRepository billerRepository;
	@Autowired
	private WalletService walletService;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private JwtService jwtService;

	@MockitoBean
	private BillerIntegrationGateway billerGateway;

	private MockMvc mockMvc;

	@BeforeEach
	void setUpMockMvc() {
		mockMvc = MockMvcBuilders.webAppContextSetup(context)
				.apply(springSecurity())
				.build();
	}

	@Test
	void processesSuccessFailureReleaseAndTimeoutHoldRetentionAgainstWalletAndLedger() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createCustomer("proc-" + suffix);
		String token = jwtService.generateToken(new AuthenticatedActor(
				customer.getUserId(), customer.getEmail(), customer.getRole().name()
		));

		Biller electroCo = billerRepository.findByCodeIgnoreCase("ELECTROCO").orElseThrow();
		BillerServiceOffering elecService = electroCo.getServices().get(0);

		walletService.topUpCustomer(
				customer.getUserId(),
				new TopUpRequest(new BigDecimal("500.00"), "TOPUP-" + suffix),
				"proc-topup-" + suffix
		);

		// 1. Confirmed success -> COMPLETED (100.00 + 2.50 fee = 102.50 captured)
		when(billerGateway.submitPayment(any()))
				.thenReturn(BillerPaymentResult.succeeded("BILLER-100", "Paid"));

		String successPayload = """
				{
				  "billerId": "%s",
				  "serviceId": "%s",
				  "amount": 100.00,
				  "inputs": { "meterNumber": "12345678" }
				}
				""".formatted(electroCo.getBillerId(), elecService.getServiceId());

		MvcResult res = mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
						.header("Idempotency-Key", "proc-ok-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content(successPayload))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.totalAmount").value(102.50))
				.andReturn();

		JsonNode node = objectMapper.readTree(res.getResponse().getContentAsString());
		String paymentId = node.get("paymentId").asString();
		String paymentRef = node.get("paymentReference").asString();

		// Replay same idempotency key -> does NOT call biller or charge twice
		mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
						.header("Idempotency-Key", "proc-ok-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content(successPayload))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.paymentId").value(paymentId));
		verify(billerGateway, times(1)).submitPayment(any());

		WalletBalanceResponse afterSuccess = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(afterSuccess.availableBalance()).isEqualByComparingTo("397.50");
		assertThat(afterSuccess.heldBalance()).isEqualByComparingTo("0.00");

		// Verify lookup by reference and history endpoints
		mockMvc.perform(get("/api/payments/reference/{ref}", paymentRef)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.paymentId").value(paymentId));

		mockMvc.perform(get("/api/payments/{id}/history", paymentId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(4));

		// 2. Confirmed failure -> FAILED then release hold -> REFUNDED
		when(billerGateway.submitPayment(any()))
				.thenReturn(BillerPaymentResult.failed("BILLER-FAIL", "Invalid account"));

		mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
						.header("Idempotency-Key", "proc-fail-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "billerId": "%s",
								  "serviceId": "%s",
								  "amount": 50.00,
								  "inputs": { "meterNumber": "12345678" }
								}
								""".formatted(electroCo.getBillerId(), elecService.getServiceId())))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("REFUNDED"))
				.andExpect(jsonPath("$.fundsHeld").value(false));

		WalletBalanceResponse afterFailureRelease = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(afterFailureRelease.availableBalance()).isEqualByComparingTo("397.50");
		assertThat(afterFailureRelease.heldBalance()).isEqualByComparingTo("0.00");

		// 3. Biller timeout -> UNKNOWN retains hold in wallet
		when(billerGateway.submitPayment(any()))
				.thenReturn(BillerPaymentResult.timeoutOrUnknown(null, "10s timeout"));

		mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
						.header("Idempotency-Key", "proc-to-" + suffix)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "billerId": "%s",
								  "serviceId": "%s",
								  "amount": 40.00,
								  "inputs": { "meterNumber": "12345678" }
								}
								""".formatted(electroCo.getBillerId(), elecService.getServiceId())))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("UNKNOWN"))
				.andExpect(jsonPath("$.fundsHeld").value(true));

		WalletBalanceResponse afterTimeout = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(afterTimeout.availableBalance()).isEqualByComparingTo("355.00");
		assertThat(afterTimeout.heldBalance()).isEqualByComparingTo("42.50");
	}

	private User createCustomer(String prefix) {
		User u = new User();
		u.setFullName(prefix);
		u.setEmail(prefix + "@paylink.eg");
		u.setPhoneNumber("016" + String.format("%08d", Math.abs(prefix.hashCode() % 100_000_000)));
		u.setPasswordHash(passwordEncoder.encode("secret123"));
		u.setRole(Role.CUSTOMER);
		u.setStatus(AccountStatus.ACTIVE);
		u.setVerificationLevel(VerificationLevel.VERIFIED);
		return userRepository.saveAndFlush(u);
	}
}
