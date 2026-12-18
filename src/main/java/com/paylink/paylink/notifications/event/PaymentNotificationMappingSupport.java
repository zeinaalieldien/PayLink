package com.paylink.paylink.notifications.event;

import com.paylink.paylink.biller.entity.Biller;
import com.paylink.paylink.biller.repository.BillerRepository;
import com.paylink.paylink.payment.entity.Payment;
import com.paylink.paylink.payment.entity.PaymentStatus;

import java.util.Locale;

/**
 * Shared pure mapping and lookup helpers for bridging Payment domain events into Notifications.
 */
public final class PaymentNotificationMappingSupport {

	public static final String DEFAULT_BILLER_NAME = "PayLink Biller";

	private PaymentNotificationMappingSupport() {
	}

	public static PaymentLifecycleStatus mapStatus(PaymentStatus oldStatus, PaymentStatus newStatus, String reason) {
		if (newStatus == null) {
			return null;
		}
		return switch (newStatus) {
			case COMPLETED -> PaymentLifecycleStatus.COMPLETED;
			case FAILED -> PaymentLifecycleStatus.FAILED;
			// Async callback failure (TopUpNet) transitions SENT_TO_BILLER/UNKNOWN -> FAILED -> REFUNDED inside one tx
			// and publishes REFUNDED directly with oldStatus = SENT_TO_BILLER or UNKNOWN.
			case REFUNDED -> (oldStatus == PaymentStatus.SENT_TO_BILLER || oldStatus == PaymentStatus.UNKNOWN)
					? PaymentLifecycleStatus.FAILED
					: null;
			case UNKNOWN -> isAsyncPendingReason(reason)
					? PaymentLifecycleStatus.PENDING
					: PaymentLifecycleStatus.UNKNOWN;
			case INITIATED, FUNDS_HELD, SENT_TO_BILLER, REJECTED -> null;
		};
	}

	public static boolean isAsyncPendingReason(String reason) {
		if (reason == null || reason.isBlank()) {
			return false;
		}
		String upper = reason.toUpperCase(Locale.ROOT);
		return upper.contains("ACCEPTED ASYNCHRONOUSLY") || upper.contains("(PENDING)");
	}

	public static String resolveBillerName(Payment payment, BillerRepository billerRepository) {
		if (payment == null || payment.getBillerId() == null) {
			return DEFAULT_BILLER_NAME;
		}
		return billerRepository.findById(payment.getBillerId())
				.map(Biller::getName)
				.filter(name -> !name.isBlank())
				.orElse(DEFAULT_BILLER_NAME);
	}

	public static String resolveFailureReason(PaymentLifecycleStatus targetStatus, String eventReason, Payment payment) {
		if (targetStatus != PaymentLifecycleStatus.FAILED) {
			return null;
		}
		if (eventReason != null && !eventReason.isBlank()) {
			return eventReason;
		}
		return payment != null ? payment.getFailureReason() : null;
	}
}
