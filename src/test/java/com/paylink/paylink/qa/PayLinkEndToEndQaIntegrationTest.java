package com.paylink.paylink.qa;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.entity.BillerServiceOffering;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.events.config.EventTopologyConstants;
import com.paylink.paylink.events.idempotency.ProcessedBrokerEventRepository;
import com.paylink.paylink.events.model.NotificationRequestedEvent;
import com.paylink.paylink.events.model.PaymentCompletedEvent;
import com.paylink.paylink.events.publisher.PayLinkEventPublisher;
import com.paylink.paylink.notifications.channel.MockEmailProvider;
import com.paylink.paylink.notifications.channel.MockPushProvider;
import com.paylink.paylink.notifications.channel.MockSmsProvider;
import com.paylink.paylink.notifications.entity.Notification;
import com.paylink.paylink.notifications.entity.NotificationAttempt;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationStatus;
import com.paylink.paylink.notifications.entity.NotificationType;
import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;
import com.paylink.paylink.notifications.repository.NotificationAttemptRepository;
import com.paylink.paylink.notifications.repository.NotificationRepository;
import com.paylink.paylink.notifications.service.NotificationService;
import com.paylink.paylink.payment.dto.PaymentDtos.CreatePaymentRequest;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;
import com.paylink.paylink.payment.gateway.BillerIntegrationGateway;
import com.paylink.paylink.payment.gateway.BillerPaymentResult;
import com.paylink.paylink.payment.repository.PaymentRepository;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.DiscrepancyResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.ReconciliationReportResponse;
import com.paylink.paylink.reconciliation.dto.ReconciliationDtos.SettlementFileUploadResponse;
import com.paylink.paylink.reconciliation.entity.DiscrepancyType;
import com.paylink.paylink.reconciliation.entity.ReconciliationStatus;
import com.paylink.paylink.security.JwtService;
import com.paylink.paylink.security.Role;
import com.paylink.paylink.wallet.dto.WalletDtos.TopUpRequest;
import com.paylink.paylink.wallet.dto.WalletDtos.WalletBalanceResponse;
import com.paylink.paylink.wallet.entity.WalletType;
import com.paylink.paylink.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Complete QA end-to-end integration test suite validating Scenarios 1-16 across
 * Payment Processing, Wallet, RabbitMQ Event Bus, Notifications & 3-Retry Lifecycle,
 * Reconciliation Engine, Security RBAC, and Spring Boot Actuator Health.
 */
@SpringBootTest
class PayLinkEndToEndQaIntegrationTest {

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private BillerRepository billerRepository;

	@Autowired
	private WalletService walletService;

	@Autowired
	private PaymentRepository paymentRepository;

	@Autowired
	private NotificationRepository notificationRepository;

	@Autowired
	private NotificationAttemptRepository attemptRepository;

	@Autowired
	private NotificationService notificationService;

	@Autowired
	private PayLinkEventPublisher eventPublisher;

	@Autowired
	private ProcessedBrokerEventRepository processedBrokerEventRepository;

	@Autowired
	@Qualifier("paylinkRabbitTemplate")
	private RabbitTemplate rabbitTemplate;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JwtService jwtService;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@MockitoBean
	private BillerIntegrationGateway billerGateway;

	private MockMvc mockMvc;

	@Autowired
	private MockSmsProvider mockSmsProvider;

	@Autowired
	private MockEmailProvider mockEmailProvider;

	@Autowired
	private MockPushProvider mockPushProvider;

	@BeforeEach
	void setUpMockMvc() {
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
				.apply(springSecurity())
				.build();
	}

	@Test
	void scenarios1And7And16SuccessfulPaymentPublishesAndConsumesNotificationsAndActuatorReportsHealthy()
			throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createAndCommitUser("qa-ok-" + suffix, "010" + digits(suffix), "qa-ok-" + suffix + "@paylink.eg", Role.CUSTOMER);
		topUp(customer.getUserId(), "500.00", "QA-TOP-OK-" + suffix);
		String token = jwtFor(customer);

		BillerTarget target = electroCoTarget();
		when(billerGateway.submitPayment(any()))
				.thenReturn(BillerPaymentResult.succeeded("ELC-QA-OK-" + suffix, "Paid cleanly"));

		String payRef = executeHttpPayment(token, target, "100.00", "qa-pay-ok-" + suffix, PaymentStatus.COMPLETED);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			List<Notification> rows = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(payRef);
			assertThat(rows).hasSize(3);
			assertThat(rows).extracting(Notification::getChannel)
					.containsExactlyInAnyOrder(NotificationChannel.SMS, NotificationChannel.EMAIL, NotificationChannel.PUSH);
			assertThat(rows).allSatisfy(n -> {
				assertThat(n.getNotificationType()).isEqualTo(NotificationType.PAYMENT_COMPLETED);
				assertThat(n.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
			});

			assertThat(mockSmsProvider.getSentMessages()).anyMatch(m -> payRef.equals(m.paymentReference()));
			assertThat(mockEmailProvider.getSentMessages()).anyMatch(m -> payRef.equals(m.paymentReference()));
			assertThat(mockPushProvider.getSentMessages()).anyMatch(m -> payRef.equals(m.paymentReference()));
		});

		// Scenario 7: PaymentCompletedEvent consumed by both notifications-consumer and reconciliation-consumer
		assertThat(processedBrokerEventRepository.findAll())
				.anyMatch(e -> "notifications-consumer".equals(e.getConsumerName()) && payRef.equals(e.getReferenceKey()))
				.anyMatch(e -> "reconciliation-consumer".equals(e.getConsumerName()) && payRef.equals(e.getReferenceKey()));

		// Verify customer notification API returns all 3 delivered records
		mockMvc.perform(get("/api/notifications/me")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(3));

		// Scenario 16: Actuator health reports DB and RabbitMQ components UP
		mockMvc.perform(get("/actuator/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"))
				.andExpect(jsonPath("$.components.db.status").value("UP"))
				.andExpect(jsonPath("$.components.rabbit.status").value("UP"));
	}

	@Test
	void scenario2FailedPaymentTriggersFailureNotifications() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createAndCommitUser("qa-fail-" + suffix, "011" + digits(suffix), "qa-fail-" + suffix + "@paylink.eg", Role.CUSTOMER);
		topUp(customer.getUserId(), "500.00", "QA-TOP-FL-" + suffix);
		String token = jwtFor(customer);

		BillerTarget target = electroCoTarget();
		when(billerGateway.submitPayment(any()))
				.thenReturn(BillerPaymentResult.failed("ELC-FAIL-" + suffix, "Subscriber meter deactivated"));

		String payRef = executeHttpPayment(token, target, "75.00", "qa-pay-fail-" + suffix, PaymentStatus.REFUNDED);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			List<Notification> rows = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(payRef);
			assertThat(rows).hasSize(3);
			assertThat(rows).allSatisfy(n -> {
				assertThat(n.getNotificationType()).isEqualTo(NotificationType.PAYMENT_FAILED);
				assertThat(n.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
				assertThat(n.getMessageBody()).contains("Subscriber meter deactivated");
			});
		});
	}

	@Test
	void scenarios3And4And5SmsFailureDoesNotBlockPaymentAndRetriesThreeTimesBeforeUndelivered() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createAndCommitUser(
				"qa-smsf-" + suffix,
				"010-fail.mock-" + digits(suffix),
				"qa-smsf-" + suffix + "@paylink.eg",
				Role.CUSTOMER
		);
		topUp(customer.getUserId(), "500.00", "QA-TOP-SF-" + suffix);
		String token = jwtFor(customer);

		BillerTarget target = electroCoTarget();
		when(billerGateway.submitPayment(any()))
				.thenReturn(BillerPaymentResult.succeeded("ELC-QA-SF-" + suffix, "Paid despite SMS outage"));

		// Scenario 3: Payment completes despite SMS failure marker
		String payRef = executeHttpPayment(token, target, "60.00", "qa-pay-sf-" + suffix, PaymentStatus.COMPLETED);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			List<Notification> rows = notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(payRef);
			assertThat(rows).hasSize(3);
			Notification sms = findByChannel(rows, NotificationChannel.SMS);
			assertThat(sms.getStatus()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
			assertThat(sms.getAttemptCount()).isEqualTo(1);
			assertThat(sms.getRetryCount()).isZero();
			assertThat(findByChannel(rows, NotificationChannel.EMAIL).getStatus()).isEqualTo(NotificationStatus.DELIVERED);
			assertThat(findByChannel(rows, NotificationChannel.PUSH).getStatus()).isEqualTo(NotificationStatus.DELIVERED);
		});

		Notification smsNotif = findByChannel(
				notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(payRef),
				NotificationChannel.SMS
		);
		UUID smsId = smsNotif.getNotificationId();

		// Scenarios 4 & 5: Execute all 3 scheduled retries and confirm final UNDELIVERED state (1 initial + 3 retries = 4 attempts)
		for (int retryRound = 1; retryRound <= 3; retryRound++) {
			int expectedRound = retryRound;
			transactionTemplate.executeWithoutResult(status -> {
				Notification n = notificationRepository.findById(smsId).orElseThrow();
				n.setNextRetryAt(Instant.now().minusSeconds(5));
				notificationRepository.saveAndFlush(n);
			});

			notificationService.retryDueNotifications();

			Notification updated = notificationRepository.findById(smsId).orElseThrow();
			assertThat(updated.getAttemptCount()).isEqualTo(1 + expectedRound);
			assertThat(updated.getRetryCount()).isEqualTo(expectedRound);
			if (expectedRound < 3) {
				assertThat(updated.getStatus()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
			} else {
				assertThat(updated.getStatus()).isEqualTo(NotificationStatus.UNDELIVERED);
				assertThat(updated.getNextRetryAt()).isNull();
			}
		}

		List<NotificationAttempt> attempts = attemptRepository.findByNotificationIdOrderByAttemptNumberAsc(smsId);
		assertThat(attempts).hasSize(4);
		assertThat(attempts.getFirst().isRetry()).isFalse();
		assertThat(attempts.subList(1, 4)).allSatisfy(a -> assertThat(a.isRetry()).isTrue());
	}

	@Test
	void scenario6DuplicateBrokerAndDomainEventsDoNotCreateDuplicateNotifications() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createAndCommitUser("qa-dup-" + suffix, "012" + digits(suffix), "qa-dup-" + suffix + "@paylink.eg", Role.CUSTOMER);
		String payRef = "PAY-QA-DUP-" + suffix;
		String sharedEventId = "evt-qa-dup-" + suffix;

		PaymentCompletedEvent event = new PaymentCompletedEvent(
				sharedEventId,
				UUID.randomUUID(),
				payRef,
				customer.getUserId(),
				UUID.randomUUID(),
				"ElectroCo",
				new BigDecimal("90.00"),
				new BigDecimal("2.50"),
				new BigDecimal("92.50"),
				"EGP",
				"BLR-DUP-" + suffix,
				Instant.now()
		);

		eventPublisher.publishPaymentCompleted(event);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
				assertThat(notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(payRef)).hasSize(3));

		// Replay 1: identical eventId across broker
		eventPublisher.publishPaymentCompleted(event);
		// Replay 2: new eventId for the exact same (paymentReference, PAYMENT_COMPLETED)
		eventPublisher.publishPaymentCompleted(new PaymentCompletedEvent(
				"evt-qa-dup-second-" + suffix,
				event.paymentId(),
				payRef,
				customer.getUserId(),
				event.billerId(),
				"ElectroCo",
				event.amount(),
				event.feeAmount(),
				event.totalAmount(),
				"EGP",
				event.billerReference(),
				Instant.now()
		));

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			assertThat(processedBrokerEventRepository.existsByConsumerNameAndEventId(
					"notifications-consumer", "evt-qa-dup-second-" + suffix)).isTrue();
			assertThat(notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(payRef)).hasSize(3);
		});
	}

	@Test
	void scenario8FailedBrokerMessageRoutesToDlqWithoutBreakingSubsequentEvents() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createAndCommitUser("qa-dlq-" + suffix, "015" + digits(suffix), "qa-dlq-" + suffix + "@paylink.eg", Role.CUSTOMER);
		drainQueue(EventTopologyConstants.NOTIFICATIONS_DLQ);

		// Permanent invalid typed message + corrupt JSON payload
		eventPublisher.publishNotificationRequested(new NotificationRequestedEvent(
				"evt-qa-invalid-" + suffix,
				"   ",
				customer.getUserId(),
				"ElectroCo",
				new BigDecimal("10.00"),
				"EGP",
				PaymentLifecycleStatus.COMPLETED,
				null,
				Instant.now()
		));

		MessageProperties badProps = new MessageProperties();
		badProps.setMessageId("evt-qa-corrupt-" + suffix);
		badProps.setContentType(MessageProperties.CONTENT_TYPE_JSON);
		badProps.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
		rabbitTemplate.send(
				EventTopologyConstants.EVENTS_EXCHANGE,
				EventTopologyConstants.ROUTING_NOTIFICATION_REQUESTED,
				new Message("{\"invalid_payload\":true}".getBytes(StandardCharsets.UTF_8), badProps)
		);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			Message dlqMsg = rabbitTemplate.receive(EventTopologyConstants.NOTIFICATIONS_DLQ, 2000);
			assertThat(dlqMsg).isNotNull();
		});
		drainQueue(EventTopologyConstants.NOTIFICATIONS_DLQ);

		// Verify listener continues processing healthy events immediately afterward
		String recoveryRef = "PAY-QA-REC-" + suffix;
		eventPublisher.publishNotificationRequested(new NotificationRequestedEvent(
				"evt-qa-after-dlq-" + suffix,
				recoveryRef,
				customer.getUserId(),
				"ElectroCo",
				new BigDecimal("35.00"),
				"EGP",
				PaymentLifecycleStatus.COMPLETED,
				null,
				Instant.now()
		));

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
				assertThat(notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(recoveryRef)).hasSize(3));
	}

	@Test
	void scenarios9To15ReconciliationUploadDiscrepanciesIdempotencyAndWalletSafety() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User customer = createAndCommitUser("qa-rec-c-" + suffix, "010" + digits(suffix), "qa-rec-c-" + suffix + "@paylink.eg", Role.CUSTOMER);
		User admin = createAndCommitUser("qa-rec-a-" + suffix, "011" + digits(suffix), "qa-rec-a-" + suffix + "@paylink.eg", Role.ADMIN);
		topUp(customer.getUserId(), "1000.00", "QA-REC-TOP-" + suffix);
		String customerToken = jwtFor(customer);
		String adminToken = jwtFor(admin);

		BillerTarget target = aquaCoTarget();
		when(billerGateway.submitPayment(any()))
				.thenReturn(BillerPaymentResult.succeeded("AQUA-1-" + suffix, "OK"))
				.thenReturn(BillerPaymentResult.succeeded("AQUA-2-" + suffix, "OK"))
				.thenReturn(BillerPaymentResult.succeeded("AQUA-3-" + suffix, "OK"));

		String matchedRef = executeHttpPayment(customerToken, target, "100.00", "qa-rec-m-" + suffix, PaymentStatus.COMPLETED);
		String amountMismatchRef = executeHttpPayment(customerToken, target, "80.00", "qa-rec-am-" + suffix, PaymentStatus.COMPLETED);
		String missingInSettlementRef = executeHttpPayment(customerToken, target, "50.00", "qa-rec-ms-" + suffix, PaymentStatus.COMPLETED);

		WalletBalanceResponse balanceBefore = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);

		LocalDate settlementDate = paymentRepository.findByPaymentReference(missingInSettlementRef)
				.orElseThrow()
				.getCreatedAt()
				.atZone(ZoneId.of("Africa/Cairo"))
				.toLocalDate();
		String settlementDateStr = settlementDate.toString();

		String csvContent = String.join("\n",
				"biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date",
				"AQUA-1-" + suffix + "," + matchedRef + ",100.00,EGP,COMPLETED," + settlementDateStr + "T11:00:00Z",
				"AQUA-2-" + suffix + "," + amountMismatchRef + ",95.00,EGP,COMPLETED," + settlementDateStr + "T11:01:00Z",
				"AQUA-MISS-" + suffix + ",PAY-MISSING-IN-DB-" + suffix + ",40.00,EGP,COMPLETED," + settlementDateStr + "T11:02:00Z",
				"AQUA-1-DUP-" + suffix + "," + matchedRef + ",100.00,EGP,COMPLETED," + settlementDateStr + "T11:03:00Z"
		) + "\n";

		MockMultipartFile multipartFile = new MockMultipartFile(
				"file",
				"aquaco-qa-" + suffix + ".csv",
				"text/csv",
				csvContent.getBytes(StandardCharsets.UTF_8)
		);

		// Scenario 9: Upload CSV file via REST endpoint
		MvcResult uploadRes = mockMvc.perform(multipart("/api/reconciliations/settlement-files")
						.file(multipartFile)
						.param("billerCode", "AQUACO")
						.param("settlementDate", settlementDateStr)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isCreated())
				.andReturn();

		SettlementFileUploadResponse uploaded = objectMapper.readValue(
				uploadRes.getResponse().getContentAsString(), SettlementFileUploadResponse.class);
		assertThat(uploaded.duplicateUpload()).isFalse();
		assertThat(uploaded.totalRecords()).isEqualTo(4);
		assertThat(uploaded.duplicateRecords()).isEqualTo(1);

		// Reprocessing identical upload returns existing file (idempotent)
		MockMultipartFile replayFile = new MockMultipartFile(
				"file",
				"aquaco-qa-" + suffix + ".csv",
				"text/csv",
				csvContent.getBytes(StandardCharsets.UTF_8)
		);
		MvcResult dupUploadRes = mockMvc.perform(multipart("/api/reconciliations/settlement-files")
						.file(replayFile)
						.param("billerCode", "AQUACO")
						.param("settlementDate", settlementDateStr)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andReturn();
		SettlementFileUploadResponse dupUpload = objectMapper.readValue(
				dupUploadRes.getResponse().getContentAsString(), SettlementFileUploadResponse.class);
		assertThat(dupUpload.duplicateUpload()).isTrue();
		assertThat(dupUpload.fileId()).isEqualTo(uploaded.fileId());

		// Scenarios 10, 11, 12, 13: Run reconciliation and verify matching + every discrepancy class
		MvcResult runRes = mockMvc.perform(post("/api/reconciliations/files/{fileId}/run", uploaded.fileId())
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isCreated())
				.andReturn();
		ReconciliationReportResponse report = objectMapper.readValue(
				runRes.getResponse().getContentAsString(), ReconciliationReportResponse.class);

		assertThat(report.overallStatus()).isEqualTo(ReconciliationStatus.DISCREPANCIES_FOUND);
		assertThat(report.matchedTransactions()).isGreaterThanOrEqualTo(1);
		assertThat(report.amountMismatches()).isEqualTo(1);
		assertThat(report.missingPaylinkTransactions()).isEqualTo(1);
		assertThat(report.missingSettlementTransactions()).isGreaterThanOrEqualTo(1);
		assertThat(report.duplicateRecords()).isEqualTo(1);
		assertThat(report.discrepancies())
				.extracting(DiscrepancyResponse::discrepancyType)
				.contains(
						DiscrepancyType.AMOUNT_MISMATCH,
						DiscrepancyType.MISSING_IN_PAYLINK,
						DiscrepancyType.MISSING_IN_SETTLEMENT,
						DiscrepancyType.DUPLICATE_SETTLEMENT_RECORD
				);
		assertThat(report.discrepancies())
				.anyMatch(d -> d.discrepancyType() == DiscrepancyType.MISSING_IN_SETTLEMENT
						&& missingInSettlementRef.equals(d.paymentReference()));

		// Scenario 14: Re-running same file is idempotent (no duplicate results or discrepancies)
		MvcResult replayRunRes = mockMvc.perform(post("/api/reconciliations/files/{fileId}/run", uploaded.fileId())
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andReturn();
		ReconciliationReportResponse replayReport = objectMapper.readValue(
				replayRunRes.getResponse().getContentAsString(), ReconciliationReportResponse.class);
		assertThat(replayReport.idempotentReplay()).isTrue();
		assertThat(replayReport.reconciliationId()).isEqualTo(report.reconciliationId());
		assertThat(replayReport.discrepancies()).hasSameSizeAs(report.discrepancies());

		// Scenario 15: Financial safety — wallet balances and all payment statuses remain untouched
		WalletBalanceResponse balanceAfter = walletService.getBalance(customer.getUserId(), WalletType.CUSTOMER);
		assertThat(balanceAfter.availableBalance()).isEqualByComparingTo(balanceBefore.availableBalance());
		assertThat(balanceAfter.heldBalance()).isEqualByComparingTo(balanceBefore.heldBalance());

		Payment matchedPayment = paymentRepository.findByPaymentReference(matchedRef).orElseThrow();
		Payment mismatchPayment = paymentRepository.findByPaymentReference(amountMismatchRef).orElseThrow();
		Payment missingPayment = paymentRepository.findByPaymentReference(missingInSettlementRef).orElseThrow();
		assertThat(matchedPayment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
		assertThat(mismatchPayment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
		assertThat(missingPayment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
	}

	private String executeHttpPayment(
			String token,
			BillerTarget target,
			String amount,
			String idempotencyKey,
			PaymentStatus expectedStatus
	) throws Exception {
		String body = objectMapper.writeValueAsString(new CreatePaymentRequest(
				target.billerId(),
				target.serviceId(),
				new BigDecimal(amount),
				null,
				Map.of(target.fieldKey(), "12345678")
		));

		MvcResult res = mockMvc.perform(post("/api/payments")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
						.header("Idempotency-Key", idempotencyKey)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isCreated())
				.andReturn();

		JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
		assertThat(json.get("status").asText()).isEqualTo(expectedStatus.name());
		return json.get("paymentReference").asText();
	}

	private User createAndCommitUser(String name, String phone, String email, Role role) {
		return transactionTemplate.execute(status -> {
			User u = new User();
			u.setFullName(name);
			u.setPhoneNumber(phone);
			u.setEmail(email);
			u.setPasswordHash(passwordEncoder.encode("Secret123!"));
			u.setRole(role);
			u.setStatus(AccountStatus.ACTIVE);
			u.setVerificationLevel(VerificationLevel.VERIFIED);
			return userRepository.saveAndFlush(u);
		});
	}

	private void topUp(UUID customerId, String amount, String ref) {
		walletService.topUpCustomer(customerId, new TopUpRequest(new BigDecimal(amount), ref), ref);
	}

	private String jwtFor(User user) {
		return jwtService.generateToken(new AuthenticatedActor(
				user.getUserId(), user.getEmail(), user.getRole().name()));
	}

	private BillerTarget electroCoTarget() {
		return transactionTemplate.execute(status -> {
			Biller b = billerRepository.findByCodeIgnoreCase("ELECTROCO").orElseThrow();
			BillerServiceOffering s = b.getServices().getFirst();
			return new BillerTarget(b.getBillerId(), s.getServiceId(), "meterNumber");
		});
	}

	private BillerTarget aquaCoTarget() {
		return transactionTemplate.execute(status -> {
			Biller b = billerRepository.findByCodeIgnoreCase("AQUACO").orElseThrow();
			BillerServiceOffering s = b.getServices().getFirst();
			return new BillerTarget(b.getBillerId(), s.getServiceId(), "subscriberNumber");
		});
	}

	private Notification findByChannel(List<Notification> rows, NotificationChannel channel) {
		return rows.stream().filter(n -> n.getChannel() == channel).findFirst().orElseThrow();
	}

	private void drainQueue(String queueName) {
		while (rabbitTemplate.receive(queueName, 100) != null) {
			// clear leftover test messages
		}
	}

	private String digits(String suffix) {
		return String.format("%08d", Math.abs(suffix.hashCode() % 100_000_000));
	}

	private record BillerTarget(UUID billerId, UUID serviceId, String fieldKey) {
	}
}
