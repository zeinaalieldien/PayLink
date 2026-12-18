package com.paylink.paylink.notifications.service;

import com.paylink.paylink.notifications.dto.NotificationDtos.RetryBatchResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Background scheduler polling for due RETRY_SCHEDULED and restart-recovered PENDING notifications.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(
		name = "paylink.notifications.retry.scheduler-enabled",
		havingValue = "true",
		matchIfMissing = true
)
public class NotificationRetryScheduler {

	private static final Logger log = LoggerFactory.getLogger(NotificationRetryScheduler.class);

	private final NotificationService notificationService;

	public NotificationRetryScheduler(NotificationService notificationService) {
		this.notificationService = notificationService;
	}

	@Scheduled(
			initialDelayString = "${paylink.notifications.retry.initial-poll-delay-ms:10000}",
			fixedDelayString = "${paylink.notifications.retry.poll-interval-ms:30000}"
	)
	public void processDueRetries() {
		RetryBatchResponse result = notificationService.retryDueNotifications();
		if (result.processedCount() > 0) {
			log.info("Notification retry batch finished: processed={}, delivered={}, rescheduled={}, undelivered={}",
					result.processedCount(), result.deliveredCount(),
					result.rescheduledCount(), result.undeliveredCount());
		}
	}
}
