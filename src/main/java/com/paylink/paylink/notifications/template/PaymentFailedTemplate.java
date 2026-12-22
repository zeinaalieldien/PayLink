package com.paylink.paylink.notifications.template;

import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationType;
import org.springframework.stereotype.Component;

import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeAmountWithCurrency;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeBillerName;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeCustomerName;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeFailureReason;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeReference;

/**
 * Reusable notification template for failed bill payments (FR-19, FR-26).
 */
@Component
public class PaymentFailedTemplate implements NotificationTemplate {

	public static final String CODE = "PAYMENT_FAILED_V1";

	@Override
	public NotificationType supports() {
		return NotificationType.PAYMENT_FAILED;
	}

	@Override
	public String templateCode() {
		return CODE;
	}

	@Override
	public RenderedNotificationMessage render(NotificationTemplateData data, NotificationChannel channel) {
		String customer = safeCustomerName(data);
		String biller = safeBillerName(data);
		String amount = safeAmountWithCurrency(data);
		String reference = safeReference(data);
		String reason = safeFailureReason(data);

		String subject = "PayLink Payment Failed - " + reference;
		String body = switch (channel) {
			case SMS -> String.format(
					"PayLink: Hi %s, your payment of %s to %s failed (%s). Ref: %s. Held funds are released.",
					customer, amount, biller, reason, reference
			);
			case PUSH -> String.format(
					"Payment of %s to %s failed: %s (Ref: %s). Any held funds are released.",
					amount, biller, reason, reference
			);
			case EMAIL -> String.format(
					"Hello %s,%n%nYour PayLink payment of %s to %s could not be completed.%n"
							+ "Payment Reference: %s%nReason: %s%n"
							+ "Any held wallet funds for this transaction have been released back to your available balance.",
					customer, amount, biller, reference, reason
			);
		};
		return new RenderedNotificationMessage(CODE, subject, body);
	}
}
