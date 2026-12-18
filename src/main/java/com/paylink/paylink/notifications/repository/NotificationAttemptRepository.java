package com.paylink.paylink.notifications.repository;

import com.paylink.paylink.notifications.entity.NotificationAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Repository storing every delivery attempt result for each notification.
 */
public interface NotificationAttemptRepository extends JpaRepository<NotificationAttempt, UUID> {

	List<NotificationAttempt> findByNotificationIdOrderByAttemptNumberAsc(UUID notificationId);
}
