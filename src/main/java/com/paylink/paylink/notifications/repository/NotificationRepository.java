package com.paylink.paylink.notifications.repository;

import com.paylink.paylink.notifications.entity.Notification;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationStatus;
import com.paylink.paylink.notifications.entity.NotificationType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * JPA repository for customer notifications and retry scheduling.
 */
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

	Optional<Notification> findByPaymentReferenceAndNotificationTypeAndChannel(
			String paymentReference,
			NotificationType notificationType,
			NotificationChannel channel
	);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT n FROM Notification n WHERE n.notificationId = :notificationId")
	Optional<Notification> findByIdForUpdate(@Param("notificationId") UUID notificationId);

	List<Notification> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

	List<Notification> findByPaymentReferenceOrderByCreatedAtDesc(String paymentReference);

	List<Notification> findByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAtAsc(
			NotificationStatus status,
			Instant now
	);

	@Query("""
			SELECT n FROM Notification n
			WHERE (n.status = com.paylink.paylink.notifications.entity.NotificationStatus.RETRY_SCHEDULED
			       AND (n.nextRetryAt IS NULL OR n.nextRetryAt <= :now))
			   OR (n.status = com.paylink.paylink.notifications.entity.NotificationStatus.PENDING
			       AND (n.nextRetryAt IS NULL OR n.nextRetryAt <= :now))
			ORDER BY COALESCE(n.nextRetryAt, n.createdAt) ASC
			""")
	List<Notification> findDueForRetryOrRecovery(@Param("now") Instant now);

	List<Notification> findByStatusOrderByCreatedAtDesc(NotificationStatus status);
}
