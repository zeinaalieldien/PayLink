package com.paylink.paylink.notifications.service;

import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.notifications.channel.EmailNotificationAdapter;
import com.paylink.paylink.notifications.channel.EmailProvider;
import com.paylink.paylink.notifications.channel.MockEmailProvider;
import com.paylink.paylink.notifications.channel.MockPushProvider;
import com.paylink.paylink.notifications.channel.MockSmsProvider;
import com.paylink.paylink.notifications.channel.NotificationChannelAdapterFactory;
import com.paylink.paylink.notifications.channel.ProviderDeliveryOutcome;
import com.paylink.paylink.notifications.channel.PushNotificationAdapter;
import com.paylink.paylink.notifications.channel.SmsNotificationAdapter;
import com.paylink.paylink.notifications.config.NotificationProperties;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationAttemptResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationDispatchSummary;
import com.paylink.paylink.notifications.dto.NotificationDtos.NotificationResponse;
import com.paylink.paylink.notifications.dto.NotificationDtos.RetryBatchResponse;
import com.paylink.paylink.notifications.entity.Notification;
import com.paylink.paylink.notifications.entity.NotificationAttempt;
import com.paylink.paylink.notifications.entity.NotificationAttemptOutcome;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationStatus;
import com.paylink.paylink.notifications.entity.NotificationType;
import com.paylink.paylink.notifications.event.PaymentLifecycleStatus;
import com.paylink.paylink.notifications.event.PaymentNotificationEventListener;
import com.paylink.paylink.notifications.event.PaymentStatusChangedEvent;
import com.paylink.paylink.notifications.repository.NotificationAttemptRepository;
import com.paylink.paylink.notifications.repository.NotificationRepository;
import com.paylink.paylink.notifications.template.NotificationTemplateRenderer;
import com.paylink.paylink.notifications.template.PaymentCompletedTemplate;
import com.paylink.paylink.notifications.template.PaymentFailedTemplate;
import com.paylink.paylink.notifications.template.PaymentPendingTemplate;
import com.paylink.paylink.notifications.template.PaymentUnknownTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceImplTest {

	@Mock
	private NotificationRepository notificationRepository;
	@Mock
	private NotificationAttemptRepository attemptRepository;
	@Mock
	private UserRepository userRepository;
	@Mock
	private AuditService auditService;

	private MockSmsProvider smsProvider;
	private MockEmailProvider emailProvider;
	private MockPushProvider pushProvider;
	private NotificationProperties properties;
	private NotificationServiceImpl service;

	private final Map<UUID, Notification> store = new ConcurrentHashMap<>();
	private final Map<UUID, List<NotificationAttempt>> attemptStore = new ConcurrentHashMap<>();
	private static final Instant FIXED_NOW = Instant.parse("2026-12-18T12:00:00Z");

	@BeforeEach
	void setUp() {
		store.clear();
		attemptStore.clear();
		properties = new NotificationProperties();
		properties.getRetry().setMaxRetries(3);
		properties.getRetry().setDelaysSeconds(List.of(30L, 60L, 120L));

		smsProvider = new MockSmsProvider(properties);
		emailProvider = new MockEmailProvider(properties);
		pushProvider = new MockPushProvider(properties);

		NotificationTemplateRenderer renderer = new NotificationTemplateRenderer(List.of(
				new PaymentCompletedTemplate(),
				new PaymentFailedTemplate(),
				new PaymentPendingTemplate(),
				new PaymentUnknownTemplate()
		));
		NotificationChannelAdapterFactory adapterFactory = new NotificationChannelAdapterFactory(List.of(
				new SmsNotificationAdapter(smsProvider),
				new EmailNotificationAdapter(emailProvider),
				new PushNotificationAdapter(pushProvider)
		));

		lenient().when(notificationRepository.saveAndFlush(any(Notification.class))).thenAnswer(inv -> saveNotif(inv.getArgument(0)));
		lenient().when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> saveNotif(inv.getArgument(0)));
		lenient().when(notificationRepository.findById(any(UUID.class))).thenAnswer(inv ->
				Optional.ofNullable(store.get(inv.getArgument(0)))
		);
		lenient().when(notificationRepository.findByIdForUpdate(any(UUID.class))).thenAnswer(inv ->
				Optional.ofNullable(store.get(inv.getArgument(0)))
		);
		lenient().when(notificationRepository.existsById(any(UUID.class))).thenAnswer(inv ->
				store.containsKey(inv.getArgument(0))
		);
		lenient().when(notificationRepository.findByPaymentReferenceAndNotificationTypeAndChannel(any(), any(), any()))
				.thenAnswer(inv -> {
					String ref = inv.getArgument(0);
					NotificationType type = inv.getArgument(1);
					NotificationChannel channel = inv.getArgument(2);
					return store.values().stream()
							.filter(n -> n.getPaymentReference().equals(ref)
									&& n.getNotificationType() == type
									&& n.getChannel() == channel)
							.findFirst();
				});
		lenient().when(notificationRepository.findDueForRetryOrRecovery(any(Instant.class)))
				.thenAnswer(inv -> {
					Instant now = inv.getArgument(0);
					return store.values().stream()
							.filter(n -> (n.getStatus() == NotificationStatus.RETRY_SCHEDULED
									&& (n.getNextRetryAt() == null || !n.getNextRetryAt().isAfter(now)))
									|| (n.getStatus() == NotificationStatus.PENDING
									&& (n.getNextRetryAt() == null || !n.getNextRetryAt().isAfter(now))))
							.toList();
				});
		lenient().when(attemptRepository.save(any(NotificationAttempt.class))).thenAnswer(inv -> {
			NotificationAttempt attempt = inv.getArgument(0);
			if (attempt.getAttemptId() == null) {
				attempt.setAttemptId(UUID.randomUUID());
			}
			attemptStore.computeIfAbsent(attempt.getNotificationId(), id -> new ArrayList<>()).add(attempt);
			return attempt;
		});
		lenient().when(attemptRepository.findByNotificationIdOrderByAttemptNumberAsc(any(UUID.class)))
				.thenAnswer(inv -> List.copyOf(attemptStore.getOrDefault(inv.getArgument(0), List.of())));

		service = new NotificationServiceImpl(
				notificationRepository,
				attemptRepository,
				userRepository,
				renderer,
				adapterFactory,
				properties,
				auditService,
				"EGP",
				Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
		);
	}

	private Notification saveNotif(Notification n) {
		if (n.getNotificationId() == null) {
			n.setNotificationId(UUID.randomUUID());
		}
		store.put(n.getNotificationId(), n);
		return n;
	}

	@Test
	void firstAttemptSucceedsAcrossChannelsAndRecordsDeliveredAttempt() {
		UUID customerId = UUID.randomUUID();
		PaymentStatusChangedEvent event = new PaymentStatusChangedEvent(
				"PAY-SMS-1", customerId, "Alaa Ayman", "alaa@paylink.eg", "01011112222",
				"ElectroCo", new BigDecimal("250.00"), "EGP",
				PaymentLifecycleStatus.COMPLETED, null, Set.of(NotificationChannel.SMS), FIXED_NOW
		);

		NotificationDispatchSummary summary = service.notifyPaymentStatus(event);

		assertThat(summary.createdCount()).isEqualTo(1);
		assertThat(summary.skippedDuplicatesCount()).isZero();
		NotificationResponse response = summary.notifications().getFirst();
		assertThat(response.status()).isEqualTo(NotificationStatus.DELIVERED);
		assertThat(response.attemptCount()).isEqualTo(1);
		assertThat(response.retryCount()).isZero();
		assertThat(response.maxRetries()).isEqualTo(3);
		assertThat(response.maxAttempts()).isEqualTo(4);
		assertThat(response.providerMessageId()).startsWith("MOCK-SMS-");
		assertThat(response.deliveredAt()).isEqualTo(FIXED_NOW);
		assertThat(smsProvider.getSentMessages()).hasSize(1);

		List<NotificationAttemptResponse> attempts = service.getNotificationAttempts(response.notificationId());
		assertThat(attempts).hasSize(1);
		assertThat(attempts.getFirst().attemptNumber()).isEqualTo(1);
		assertThat(attempts.getFirst().retry()).isFalse();
		assertThat(attempts.getFirst().outcome()).isEqualTo(NotificationAttemptOutcome.DELIVERED);
	}

	@Test
	void firstAttemptFailsSecondSucceedsTransitionsToDelivered() {
		UUID customerId = UUID.randomUUID();
		PaymentStatusChangedEvent event = new PaymentStatusChangedEvent(
				"PAY-RETRY-1", customerId, "Alaa Ayman", "user@fail.mock.eg", "01011112222",
				"ElectroCo", new BigDecimal("100.00"), "EGP",
				PaymentLifecycleStatus.COMPLETED, null, Set.of(NotificationChannel.EMAIL), FIXED_NOW
		);

		NotificationResponse initial = service.notifyPaymentStatus(event).notifications().getFirst();
		assertThat(initial.status()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
		assertThat(initial.attemptCount()).isEqualTo(1);
		assertThat(initial.retryCount()).isZero();
		assertThat(initial.nextRetryAt()).isEqualTo(FIXED_NOW.plusSeconds(30));

		// Simulate gateway recovery before retry #1
		Notification stored = store.get(initial.notificationId());
		stored.setRecipient("alaa@paylink.eg");
		stored.setNextRetryAt(FIXED_NOW);

		RetryBatchResponse batch = service.retryDueNotifications();
		assertThat(batch.processedCount()).isEqualTo(1);
		assertThat(batch.deliveredCount()).isEqualTo(1);
		assertThat(stored.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
		assertThat(stored.getAttemptCount()).isEqualTo(2);
		assertThat(stored.getRetryCount()).isEqualTo(1);
		assertThat(stored.getLastError()).isNull();
		assertThat(stored.getNextRetryAt()).isNull();
		assertThat(stored.getDeliveredAt()).isEqualTo(FIXED_NOW);

		List<NotificationAttemptResponse> attempts = service.getNotificationAttempts(stored.getNotificationId());
		assertThat(attempts).hasSize(2);
		assertThat(attempts.get(0).retry()).isFalse();
		assertThat(attempts.get(0).outcome()).isEqualTo(NotificationAttemptOutcome.TRANSIENT_FAILURE);
		assertThat(attempts.get(1).retry()).isTrue();
		assertThat(attempts.get(1).outcome()).isEqualTo(NotificationAttemptOutcome.DELIVERED);
	}

	@Test
	void twoAttemptsFailThirdSucceedsTransitionsToDelivered() {
		UUID customerId = UUID.randomUUID();
		PaymentStatusChangedEvent event = new PaymentStatusChangedEvent(
				"PAY-RETRY-2", customerId, "Salma Mohamed", "salma@paylink.eg", "010-fail.mock",
				"AquaCo", new BigDecimal("85.00"), "EGP",
				PaymentLifecycleStatus.FAILED, "Meter offline", Set.of(NotificationChannel.SMS), FIXED_NOW
		);

		NotificationResponse initial = service.notifyPaymentStatus(event).notifications().getFirst();
		Notification stored = store.get(initial.notificationId());
		assertThat(stored.getStatus()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
		assertThat(stored.getAttemptCount()).isEqualTo(1);
		assertThat(stored.getNextRetryAt()).isEqualTo(FIXED_NOW.plusSeconds(30));

		// Retry #1 fails -> scheduled for retry #2 at +60s
		stored.setNextRetryAt(FIXED_NOW);
		RetryBatchResponse retry1 = service.retryDueNotifications();
		assertThat(retry1.rescheduledCount()).isEqualTo(1);
		assertThat(stored.getStatus()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
		assertThat(stored.getAttemptCount()).isEqualTo(2);
		assertThat(stored.getRetryCount()).isEqualTo(1);
		assertThat(stored.getNextRetryAt()).isEqualTo(FIXED_NOW.plusSeconds(60));

		// Retry #2 succeeds -> DELIVERED
		stored.setRecipient("01012345678");
		stored.setNextRetryAt(FIXED_NOW);
		RetryBatchResponse retry2 = service.retryDueNotifications();
		assertThat(retry2.deliveredCount()).isEqualTo(1);
		assertThat(stored.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
		assertThat(stored.getAttemptCount()).isEqualTo(3);
		assertThat(stored.getRetryCount()).isEqualTo(2);
		assertThat(service.getNotificationAttempts(stored.getNotificationId())).hasSize(3);
	}

	@Test
	void initialAttemptAndThreeRetriesFailBecomesUndeliveredAndNeverLoops() {
		UUID customerId = UUID.randomUUID();
		PaymentStatusChangedEvent event = new PaymentStatusChangedEvent(
				"PAY-FAIL-ALL", customerId, "Test User", "user@fail.mock.eg", "01011112222",
				"ElectroCo", new BigDecimal("100.00"), "EGP",
				PaymentLifecycleStatus.COMPLETED, null, Set.of(NotificationChannel.EMAIL), FIXED_NOW
		);

		NotificationResponse initial = service.notifyPaymentStatus(event).notifications().getFirst();
		Notification stored = store.get(initial.notificationId());
		assertThat(initial.status()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
		assertThat(initial.attemptCount()).isEqualTo(1);
		assertThat(initial.retryCount()).isZero();
		assertThat(initial.nextRetryAt()).isEqualTo(FIXED_NOW.plusSeconds(30));

		// Retry #1 fails -> next delay 60s
		stored.setNextRetryAt(FIXED_NOW);
		RetryBatchResponse retry1 = service.retryDueNotifications();
		assertThat(retry1.rescheduledCount()).isEqualTo(1);
		assertThat(stored.getAttemptCount()).isEqualTo(2);
		assertThat(stored.getRetryCount()).isEqualTo(1);
		assertThat(stored.getStatus()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
		assertThat(stored.getNextRetryAt()).isEqualTo(FIXED_NOW.plusSeconds(60));

		// Retry #2 fails -> next delay 120s
		stored.setNextRetryAt(FIXED_NOW);
		RetryBatchResponse retry2 = service.retryDueNotifications();
		assertThat(retry2.rescheduledCount()).isEqualTo(1);
		assertThat(stored.getAttemptCount()).isEqualTo(3);
		assertThat(stored.getRetryCount()).isEqualTo(2);
		assertThat(stored.getStatus()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
		assertThat(stored.getNextRetryAt()).isEqualTo(FIXED_NOW.plusSeconds(120));

		// Retry #3 (final retry) fails -> UNDELIVERED
		stored.setNextRetryAt(FIXED_NOW);
		RetryBatchResponse retry3 = service.retryDueNotifications();
		assertThat(retry3.undeliveredCount()).isEqualTo(1);
		assertThat(stored.getAttemptCount()).isEqualTo(4);
		assertThat(stored.getRetryCount()).isEqualTo(3);
		assertThat(stored.getStatus()).isEqualTo(NotificationStatus.UNDELIVERED);
		assertThat(stored.getNextRetryAt()).isNull();
		assertThat(stored.getLastError()).contains("Simulated mock SMTP gateway failure");

		// Subsequent scheduler polls must NOT retry UNDELIVERED notifications (no infinite loop)
		RetryBatchResponse afterExhaustion = service.retryDueNotifications();
		assertThat(afterExhaustion.processedCount()).isZero();
		assertThat(stored.getAttemptCount()).isEqualTo(4);

		List<NotificationAttemptResponse> attempts = service.getNotificationAttempts(stored.getNotificationId());
		assertThat(attempts).hasSize(4);
		assertThat(attempts).extracting(NotificationAttemptResponse::attemptNumber).containsExactly(1, 2, 3, 4);
		assertThat(attempts).extracting(NotificationAttemptResponse::retry).containsExactly(false, true, true, true);
		assertThat(attempts).allSatisfy(a -> assertThat(a.outcome()).isEqualTo(NotificationAttemptOutcome.TRANSIENT_FAILURE));

		// Admin manual recovery remains possible after fixing recipient, and rejects re-sending once DELIVERED
		stored.setRecipient("recovered@paylink.eg");
		UUID adminId = UUID.randomUUID();
		NotificationResponse recovered = service.retryNotification(stored.getNotificationId(), adminId);
		assertThat(recovered.status()).isEqualTo(NotificationStatus.DELIVERED);
		assertThat(recovered.attemptCount()).isEqualTo(5);
		verify(auditService).record(eq(adminId), eq("NOTIFICATION_DELIVERED"), eq("NOTIFICATION"),
				eq(stored.getNotificationId().toString()), any());

		assertThatThrownBy(() -> service.retryNotification(stored.getNotificationId(), adminId))
				.isInstanceOf(InvalidOperationException.class);
	}

	@Test
	void permanentFailureAndProviderExceptionsAreHandledSafelyWithoutInfiniteLoops() {
		UUID customerId = UUID.randomUUID();

		// Permanent invalid recipient fails immediately to UNDELIVERED without scheduling retries
		NotificationResponse invalidEmail = service.notifyPaymentStatus(new PaymentStatusChangedEvent(
				"PAY-PERM-1", customerId, "Test", "user@invalid.mock.eg", "01011112222",
				"ElectroCo", BigDecimal.TEN, "EGP",
				PaymentLifecycleStatus.COMPLETED, null, Set.of(NotificationChannel.EMAIL), FIXED_NOW
		)).notifications().getFirst();

		assertThat(invalidEmail.status()).isEqualTo(NotificationStatus.UNDELIVERED);
		assertThat(invalidEmail.attemptCount()).isEqualTo(1);
		assertThat(invalidEmail.retryCount()).isZero();
		assertThat(invalidEmail.nextRetryAt()).isNull();
		assertThat(service.getNotificationAttempts(invalidEmail.notificationId()).getFirst().outcome())
				.isEqualTo(NotificationAttemptOutcome.PERMANENT_FAILURE);

		// Provider throwing RuntimeException is caught, recorded, and retried safely
		AtomicInteger calls = new AtomicInteger(0);
		EmailProvider flakyThrowingProvider = (email, subject, body, ref) -> {
			if (calls.incrementAndGet() == 1) {
				throw new IllegalStateException("SMTP socket reset");
			}
			return ProviderDeliveryOutcome.success("MOCK-RECOVERED-1");
		};
		NotificationTemplateRenderer renderer = new NotificationTemplateRenderer(List.of(
				new PaymentCompletedTemplate(),
				new PaymentFailedTemplate(),
				new PaymentPendingTemplate(),
				new PaymentUnknownTemplate()
		));
		NotificationServiceImpl flakyService = new NotificationServiceImpl(
				notificationRepository,
				attemptRepository,
				userRepository,
				renderer,
				new NotificationChannelAdapterFactory(List.of(new EmailNotificationAdapter(flakyThrowingProvider))),
				properties,
				auditService,
				"EGP",
				Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
		);

		NotificationResponse afterException = flakyService.notifyPaymentStatus(new PaymentStatusChangedEvent(
				"PAY-EX-1", customerId, "Test", "ok@paylink.eg", "01011112222",
				"ElectroCo", BigDecimal.TEN, "EGP",
				PaymentLifecycleStatus.COMPLETED, null, Set.of(NotificationChannel.EMAIL), FIXED_NOW
		)).notifications().getFirst();

		assertThat(afterException.status()).isEqualTo(NotificationStatus.RETRY_SCHEDULED);
		assertThat(afterException.lastError()).contains("SMTP socket reset");

		Notification stored = store.get(afterException.notificationId());
		stored.setNextRetryAt(FIXED_NOW);
		RetryBatchResponse recoveredBatch = flakyService.retryDueNotifications();
		assertThat(recoveredBatch.deliveredCount()).isEqualTo(1);
		assertThat(stored.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
	}

	@Test
	void duplicateEventProtectionSkipsAlreadyCreatedChannelNotifications() {
		UUID customerId = UUID.randomUUID();
		PaymentStatusChangedEvent completedEvent = new PaymentStatusChangedEvent(
				"PAY-DUP-1", customerId, "Joudy Moamen", "joudy@paylink.eg", "01099998888",
				"ElectroCo", new BigDecimal("300.00"), "EGP",
				PaymentLifecycleStatus.COMPLETED, null, null, FIXED_NOW
		);

		NotificationDispatchSummary first = service.notifyPaymentStatus(completedEvent);
		NotificationDispatchSummary duplicate = service.notifyPaymentStatus(completedEvent);

		assertThat(first.createdCount()).isEqualTo(3);
		assertThat(first.skippedDuplicatesCount()).isZero();
		assertThat(duplicate.createdCount()).isZero();
		assertThat(duplicate.skippedDuplicatesCount()).isEqualTo(3);
		assertThat(smsProvider.getSentMessages()).hasSize(1);
		assertThat(emailProvider.getSentMessages()).hasSize(1);
		assertThat(pushProvider.getSentMessages()).hasSize(1);

		// Different status (UNKNOWN vs COMPLETED) for the same reference still notifies
		PaymentStatusChangedEvent unknownFirst = new PaymentStatusChangedEvent(
				"PAY-DUP-2", customerId, "Joudy Moamen", "joudy@paylink.eg", "01099998888",
				"ElectroCo", new BigDecimal("300.00"), "EGP",
				PaymentLifecycleStatus.UNKNOWN, null, Set.of(NotificationChannel.SMS), FIXED_NOW
		);
		PaymentStatusChangedEvent completedLater = new PaymentStatusChangedEvent(
				"PAY-DUP-2", customerId, "Joudy Moamen", "joudy@paylink.eg", "01099998888",
				"ElectroCo", new BigDecimal("300.00"), "EGP",
				PaymentLifecycleStatus.COMPLETED, null, Set.of(NotificationChannel.SMS), FIXED_NOW
		);

		assertThat(service.notifyPaymentStatus(unknownFirst).createdCount()).isEqualTo(1);
		assertThat(service.notifyPaymentStatus(completedLater).createdCount()).isEqualTo(1);
		assertThat(smsProvider.getSentMessages()).hasSize(3);
	}

	@Test
	void enrichesContactDetailsFromUserRepositoryAndRejectsUnknownCustomer() {
		UUID customerId = UUID.randomUUID();
		User user = new User();
		user.setUserId(customerId);
		user.setFullName("Enriched User");
		user.setEmail("enriched@paylink.eg");
		user.setPhoneNumber("01234567890");
		when(userRepository.findById(customerId)).thenReturn(Optional.of(user));

		PaymentStatusChangedEvent event = PaymentStatusChangedEvent.of(
				"PAY-ENR-1", customerId, "AquaCo", new BigDecimal("75.00"), "EGP",
				PaymentLifecycleStatus.PENDING, null
		);

		NotificationDispatchSummary summary = service.notifyPaymentStatus(event);
		assertThat(summary.createdCount()).isEqualTo(3);
		assertThat(smsProvider.getSentMessages().getFirst().phoneNumber()).isEqualTo("01234567890");
		assertThat(emailProvider.getSentMessages().getFirst().emailAddress()).isEqualTo("enriched@paylink.eg");

		UUID missingUser = UUID.randomUUID();
		when(userRepository.findById(missingUser)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.notifyPaymentStatus(PaymentStatusChangedEvent.of(
				"PAY-MISS-1", missingUser, "AquaCo", BigDecimal.TEN, "EGP",
				PaymentLifecycleStatus.COMPLETED, null
		))).isInstanceOf(ResourceNotFoundException.class);
	}

	@Test
	void eventListenerSwallowsExceptionsSoUpstreamPaymentFlowIsProtected() {
		PaymentNotificationEventListener listener = new PaymentNotificationEventListener(event -> {
			throw new IllegalStateException("downstream error");
		});

		listener.onPaymentStatusChanged(PaymentStatusChangedEvent.of(
				"PAY-EVT-1", UUID.randomUUID(), "ElectroCo", BigDecimal.TEN, "EGP",
				PaymentLifecycleStatus.COMPLETED, null
		));
	}
}
