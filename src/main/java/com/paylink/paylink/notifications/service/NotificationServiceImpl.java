package com.paylink.paylink.notifications.service;

import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.notifications.channel.NotificationChannelAdapter;
import com.paylink.paylink.notifications.channel.NotificationChannelAdapterFactory;
import com.paylink.paylink.notifications.channel.NotificationChannelRequest;
import com.paylink.paylink.notifications.channel.ProviderDeliveryOutcome;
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
import com.paylink.paylink.notifications.event.PaymentStatusChangedEvent;
import com.paylink.paylink.notifications.repository.NotificationAttemptRepository;
import com.paylink.paylink.notifications.repository.NotificationRepository;
import com.paylink.paylink.notifications.template.NotificationTemplateData;
import com.paylink.paylink.notifications.template.NotificationTemplateRenderer;
import com.paylink.paylink.notifications.template.RenderedNotificationMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Orchestrates template rendering, duplicate-event protection, multi-channel dispatch,
 * per-attempt persistence, and bounded retry scheduling for customer notifications (FR-23, FR-26).
 */
@Service
public class NotificationServiceImpl implements NotificationService {

	private static final Logger log = LoggerFactory.getLogger(NotificationServiceImpl.class);

	private final NotificationRepository notificationRepository;
	private final NotificationAttemptRepository attemptRepository;
	private final UserRepository userRepository;
	private final NotificationTemplateRenderer templateRenderer;
	private final NotificationChannelAdapterFactory adapterFactory;
	private final NotificationProperties properties;
	private final AuditService auditService;
	private final String defaultCurrency;
	private final Clock clock;

	@Autowired
	public NotificationServiceImpl(
			NotificationRepository notificationRepository,
			NotificationAttemptRepository attemptRepository,
			UserRepository userRepository,
			NotificationTemplateRenderer templateRenderer,
			NotificationChannelAdapterFactory adapterFactory,
			NotificationProperties properties,
			AuditService auditService,
			@Value("${paylink.app.currency:EGP}") String defaultCurrency
	) {
		this(
				notificationRepository,
				attemptRepository,
				userRepository,
				templateRenderer,
				adapterFactory,
				properties,
				auditService,
				defaultCurrency,
				Clock.systemUTC()
		);
	}

	NotificationServiceImpl(
			NotificationRepository notificationRepository,
			NotificationAttemptRepository attemptRepository,
			UserRepository userRepository,
			NotificationTemplateRenderer templateRenderer,
			NotificationChannelAdapterFactory adapterFactory,
			NotificationProperties properties,
			AuditService auditService,
			String defaultCurrency,
			Clock clock
	) {
		this.notificationRepository = notificationRepository;
		this.attemptRepository = attemptRepository;
		this.userRepository = userRepository;
		this.templateRenderer = templateRenderer;
		this.adapterFactory = adapterFactory;
		this.properties = properties;
		this.auditService = auditService;
		this.defaultCurrency = defaultCurrency;
		this.clock = clock;
	}

	@Override
	@Transactional
	public NotificationDispatchSummary notifyPaymentStatus(PaymentStatusChangedEvent event) {
		validateEvent(event);
		String reference = event.paymentReference().trim();
		NotificationType notificationType = event.status().toNotificationType();
		ResolvedContact contact = resolveContact(event);
		String currency = isBlank(event.currency()) ? defaultCurrency : event.currency().trim().toUpperCase();

		NotificationTemplateData templateData = new NotificationTemplateData(
				contact.fullName(),
				reference,
				event.billerName(),
				event.amount(),
				currency,
				event.failureReason()
		);

		Set<NotificationChannel> targetChannels = resolveChannels(event.channels());
		List<NotificationResponse> responses = new ArrayList<>();
		int createdCount = 0;
		int skippedDuplicatesCount = 0;

		for (NotificationChannel channel : targetChannels) {
			Optional<Notification> existing = notificationRepository.findByPaymentReferenceAndNotificationTypeAndChannel(
					reference, notificationType, channel
			);
			if (existing.isPresent()) {
				skippedDuplicatesCount++;
				responses.add(toResponse(existing.get()));
				log.debug("Duplicate notification event ignored for ref={}, type={}, channel={}",
						reference, notificationType, channel);
				continue;
			}

			RenderedNotificationMessage rendered = templateRenderer.render(notificationType, channel, templateData);
			int configuredMaxRetries = properties.getRetry().getMaxRetries();
			Notification notification = new Notification();
			notification.setPaymentReference(reference);
			notification.setCustomerId(event.customerId());
			notification.setChannel(channel);
			notification.setNotificationType(notificationType);
			notification.setTemplateCode(rendered.templateCode());
			notification.setRecipient(resolveRecipient(channel, contact, event.customerId()));
			notification.setSubject(rendered.subject());
			notification.setMessageBody(rendered.body());
			notification.setStatus(NotificationStatus.PENDING);
			notification.setAttemptCount(0);
			notification.setRetryCount(0);
			notification.setMaxRetries(configuredMaxRetries);
			notification.setMaxAttempts(1 + configuredMaxRetries);
			notification.setCreatedAt(nowMicros());

			Notification saved;
			try {
				saved = notificationRepository.saveAndFlush(notification);
			} catch (DataIntegrityViolationException ex) {
				Optional<Notification> concurrent = notificationRepository
						.findByPaymentReferenceAndNotificationTypeAndChannel(reference, notificationType, channel);
				if (concurrent.isPresent()) {
					skippedDuplicatesCount++;
					responses.add(toResponse(concurrent.get()));
					continue;
				}
				throw ex;
			}

			createdCount++;
			dispatchAndPersist(saved, false, null);
			responses.add(toResponse(saved));
		}

		return new NotificationDispatchSummary(
				reference,
				notificationType,
				createdCount,
				skippedDuplicatesCount,
				List.copyOf(responses)
		);
	}

	@Override
	@Transactional(readOnly = true)
	public List<NotificationResponse> getCustomerNotifications(UUID customerId) {
		if (customerId == null) {
			throw new InvalidOperationException("Customer ID is required");
		}
		return notificationRepository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
				.map(this::toResponse)
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<NotificationResponse> getNotificationsByPaymentReference(String paymentReference) {
		if (isBlank(paymentReference)) {
			throw new InvalidOperationException("Payment reference is required");
		}
		return notificationRepository.findByPaymentReferenceOrderByCreatedAtDesc(paymentReference.trim()).stream()
				.map(this::toResponse)
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public List<NotificationAttemptResponse> getNotificationAttempts(UUID notificationId) {
		if (notificationId == null) {
			throw new InvalidOperationException("Notification ID is required");
		}
		if (!notificationRepository.existsById(notificationId)) {
			throw new ResourceNotFoundException("Notification not found: " + notificationId);
		}
		return attemptRepository.findByNotificationIdOrderByAttemptNumberAsc(notificationId).stream()
				.map(this::toAttemptResponse)
				.toList();
	}

	@Override
	@Transactional
	public NotificationResponse retryNotification(UUID notificationId, UUID actorUserId) {
		Notification notification = lockOrFindNotification(notificationId)
				.orElseThrow(() -> new ResourceNotFoundException("Notification not found: " + notificationId));
		if (notification.getStatus() == NotificationStatus.DELIVERED) {
			throw new InvalidOperationException("Notification has already been delivered");
		}
		boolean isRetryAttempt = notification.getAttemptCount() > 0;
		if (isRetryAttempt && notification.getRetryCount() >= notification.getMaxRetries()) {
			int nextMaxRetries = notification.getRetryCount() + 1;
			notification.setMaxRetries(nextMaxRetries);
			notification.setMaxAttempts(1 + nextMaxRetries);
		}
		dispatchAndPersist(notification, isRetryAttempt, actorUserId);
		return toResponse(notification);
	}

	@Override
	@Transactional
	public RetryBatchResponse retryDueNotifications() {
		Instant now = nowMicros();
		List<Notification> candidates = notificationRepository.findDueForRetryOrRecovery(now);
		int processed = 0;
		int delivered = 0;
		int rescheduled = 0;
		int undelivered = 0;

		for (Notification candidate : candidates) {
			Notification locked = lockOrFindNotification(candidate.getNotificationId()).orElse(null);
			if (locked == null || isTerminal(locked.getStatus())) {
				continue;
			}
			// Guard against stale schedule timestamps after concurrent updates
			if (locked.getStatus() == NotificationStatus.RETRY_SCHEDULED
					&& locked.getNextRetryAt() != null
					&& locked.getNextRetryAt().isAfter(now)) {
				continue;
			}

			boolean isRetryAttempt = locked.getAttemptCount() > 0;
			if (isRetryAttempt && locked.getRetryCount() >= locked.getMaxRetries()) {
				// Safety guard against infinite retry loops on pre-existing exhausted rows
				locked.setStatus(NotificationStatus.UNDELIVERED);
				locked.setNextRetryAt(null);
				notificationRepository.save(locked);
				processed++;
				undelivered++;
				continue;
			}

			processed++;
			dispatchAndPersist(locked, isRetryAttempt, null);
			switch (locked.getStatus()) {
				case DELIVERED -> delivered++;
				case RETRY_SCHEDULED -> rescheduled++;
				case UNDELIVERED, PENDING -> undelivered++;
			}
		}

		return new RetryBatchResponse(processed, delivered, rescheduled, undelivered);
	}

	private void dispatchAndPersist(Notification notification, boolean isRetryAttempt, UUID actorUserId) {
		ProviderDeliveryOutcome outcome;
		try {
			NotificationChannelAdapter adapter = adapterFactory.forChannel(notification.getChannel());
			NotificationChannelRequest request = new NotificationChannelRequest(
					notification.getNotificationId(),
					notification.getCustomerId(),
					notification.getPaymentReference(),
					notification.getRecipient(),
					notification.getSubject(),
					notification.getMessageBody()
			);
			outcome = adapter.deliver(request);
			if (outcome == null) {
				outcome = ProviderDeliveryOutcome.failure("Provider returned null outcome");
			}
		} catch (InvalidOperationException | IllegalArgumentException ex) {
			log.warn("Permanent notification validation/config failure for id={}, channel={}: {}",
					notification.getNotificationId(), notification.getChannel(), ex.getMessage());
			outcome = ProviderDeliveryOutcome.permanentFailure(ex.getMessage());
		} catch (RuntimeException ex) {
			log.error("Notification adapter error for id={}, channel={}",
					notification.getNotificationId(), notification.getChannel(), ex);
			outcome = ProviderDeliveryOutcome.failure(
					ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()
			);
		}

		Instant attemptTime = nowMicros();
		int nextAttemptNumber = notification.getAttemptCount() + 1;
		int nextRetryCount = isRetryAttempt ? notification.getRetryCount() + 1 : notification.getRetryCount();

		notification.setAttemptCount(nextAttemptNumber);
		notification.setRetryCount(nextRetryCount);
		notification.setLastAttemptAt(attemptTime);

		if (outcome.delivered()) {
			notification.setStatus(NotificationStatus.DELIVERED);
			notification.setProviderMessageId(outcome.providerMessageId());
			notification.setLastError(null);
			notification.setNextRetryAt(null);
			notification.setDeliveredAt(attemptTime);
			notificationRepository.save(notification);

			recordAttempt(
					notification.getNotificationId(),
					nextAttemptNumber,
					isRetryAttempt,
					NotificationAttemptOutcome.DELIVERED,
					outcome.providerMessageId(),
					null,
					attemptTime,
					null
			);
			auditService.record(
					actorUserId,
					"NOTIFICATION_DELIVERED",
					"NOTIFICATION",
					notification.getNotificationId().toString(),
					"channel=" + notification.getChannel()
							+ ", type=" + notification.getNotificationType()
							+ ", ref=" + notification.getPaymentReference()
							+ ", attempt=" + nextAttemptNumber
							+ ", retryCount=" + nextRetryCount
			);
			return;
		}

		String errorMessage = truncate(outcome.errorMessage(), 500);
		notification.setLastError(errorMessage);

		boolean canScheduleRetry = !outcome.permanentFailure() && nextRetryCount < notification.getMaxRetries();
		Instant nextRetryAt = null;
		NotificationAttemptOutcome attemptOutcome;

		if (canScheduleRetry) {
			nextRetryAt = computeNextRetryAt(attemptTime, nextRetryCount);
			notification.setStatus(NotificationStatus.RETRY_SCHEDULED);
			notification.setNextRetryAt(nextRetryAt);
			attemptOutcome = NotificationAttemptOutcome.TRANSIENT_FAILURE;
		} else {
			notification.setStatus(NotificationStatus.UNDELIVERED);
			notification.setNextRetryAt(null);
			attemptOutcome = outcome.permanentFailure()
					? NotificationAttemptOutcome.PERMANENT_FAILURE
					: NotificationAttemptOutcome.TRANSIENT_FAILURE;
		}

		notificationRepository.save(notification);
		recordAttempt(
				notification.getNotificationId(),
				nextAttemptNumber,
				isRetryAttempt,
				attemptOutcome,
				null,
				errorMessage,
				attemptTime,
				nextRetryAt
		);
		auditService.record(
				actorUserId,
				notification.getStatus() == NotificationStatus.RETRY_SCHEDULED
						? "NOTIFICATION_RETRY_SCHEDULED"
						: "NOTIFICATION_UNDELIVERED",
				"NOTIFICATION",
				notification.getNotificationId().toString(),
				"channel=" + notification.getChannel()
						+ ", type=" + notification.getNotificationType()
						+ ", ref=" + notification.getPaymentReference()
						+ ", attempt=" + nextAttemptNumber
						+ ", retryCount=" + nextRetryCount
						+ ", permanent=" + outcome.permanentFailure()
						+ ", error=" + errorMessage
		);
	}

	private void recordAttempt(
			UUID notificationId,
			int attemptNumber,
			boolean isRetry,
			NotificationAttemptOutcome outcome,
			String providerMessageId,
			String errorMessage,
			Instant attemptedAt,
			Instant nextRetryAt
	) {
		NotificationAttempt attempt = new NotificationAttempt();
		attempt.setNotificationId(notificationId);
		attempt.setAttemptNumber(attemptNumber);
		attempt.setRetry(isRetry);
		attempt.setOutcome(outcome);
		attempt.setProviderMessageId(providerMessageId);
		attempt.setErrorMessage(errorMessage);
		attempt.setAttemptedAt(attemptedAt);
		attempt.setNextRetryAt(nextRetryAt);
		attemptRepository.save(attempt);
	}

	private Optional<Notification> lockOrFindNotification(UUID notificationId) {
		Optional<Notification> locked = notificationRepository.findByIdForUpdate(notificationId);
		return locked.isPresent() ? locked : notificationRepository.findById(notificationId);
	}

	private static boolean isTerminal(NotificationStatus status) {
		return status == NotificationStatus.DELIVERED || status == NotificationStatus.UNDELIVERED;
	}

	private void validateEvent(PaymentStatusChangedEvent event) {
		if (event == null) {
			throw new InvalidOperationException("Payment notification event is required");
		}
		if (isBlank(event.paymentReference())) {
			throw new InvalidOperationException("Payment reference is required");
		}
		if (event.customerId() == null) {
			throw new InvalidOperationException("Customer ID is required");
		}
		if (event.status() == null) {
			throw new InvalidOperationException("Payment lifecycle status is required");
		}
	}

	private ResolvedContact resolveContact(PaymentStatusChangedEvent event) {
		String name = event.customerName();
		String email = event.customerEmail();
		String phone = event.customerPhone();
		if (!isBlank(name) && !isBlank(email) && !isBlank(phone)) {
			return new ResolvedContact(name.trim(), email.trim(), phone.trim());
		}
		User user = userRepository.findById(event.customerId())
				.orElseThrow(() -> new ResourceNotFoundException("User not found: " + event.customerId()));
		return new ResolvedContact(
				isBlank(name) ? user.getFullName() : name.trim(),
				isBlank(email) ? user.getEmail() : email.trim(),
				isBlank(phone) ? user.getPhoneNumber() : phone.trim()
		);
	}

	private Set<NotificationChannel> resolveChannels(Set<NotificationChannel> requestedChannels) {
		if (requestedChannels != null && !requestedChannels.isEmpty()) {
			return new LinkedHashSet<>(requestedChannels);
		}
		return new LinkedHashSet<>(properties.getDefaultChannels());
	}

	private String resolveRecipient(NotificationChannel channel, ResolvedContact contact, UUID customerId) {
		return switch (channel) {
			case SMS -> contact.phoneNumber();
			case EMAIL -> contact.email();
			case PUSH -> "push:" + customerId;
		};
	}

	private Instant computeNextRetryAt(Instant from, int completedRetries) {
		long delaySeconds = properties.getRetry().delaySecondsForRetry(completedRetries);
		return from.plusSeconds(Math.max(1L, delaySeconds)).truncatedTo(ChronoUnit.MICROS);
	}

	private Instant nowMicros() {
		return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
	}

	private NotificationResponse toResponse(Notification n) {
		return new NotificationResponse(
				n.getNotificationId(),
				n.getPaymentReference(),
				n.getCustomerId(),
				n.getChannel(),
				n.getNotificationType(),
				n.getTemplateCode(),
				n.getRecipient(),
				n.getSubject(),
				n.getMessageBody(),
				n.getStatus(),
				n.getAttemptCount(),
				n.getRetryCount(),
				n.getMaxRetries(),
				n.getMaxAttempts(),
				n.getProviderMessageId(),
				n.getLastError(),
				n.getNextRetryAt(),
				n.getCreatedAt(),
				n.getLastAttemptAt(),
				n.getDeliveredAt()
		);
	}

	private NotificationAttemptResponse toAttemptResponse(NotificationAttempt a) {
		return new NotificationAttemptResponse(
				a.getAttemptId(),
				a.getNotificationId(),
				a.getAttemptNumber(),
				a.isRetry(),
				a.getOutcome(),
				a.getProviderMessageId(),
				a.getErrorMessage(),
				a.getAttemptedAt(),
				a.getNextRetryAt()
		);
	}

	private static String truncate(String value, int maxLength) {
		if (value == null || value.isBlank()) {
			return "Delivery failed";
		}
		String trimmed = value.trim();
		return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	private record ResolvedContact(String fullName, String email, String phoneNumber) {
	}
}
