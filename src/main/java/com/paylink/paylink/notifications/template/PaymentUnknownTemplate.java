package com.paylink.paylink.notifications.template;

import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationType;
import org.springframework.stereotype.Component;

import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeAmountWithCurrency;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeBillerName;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeCustomerName;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeReference;

/**
 * Reusable notification template for timed-out / unknown-status payments under verification (FR-13).
 */
@Component
public class PaymentUnknownTemplate implements NotificationTemplate {

	public static final String CODE = "PAYMENT_UNKNOWN_V1";

	@Override
	public NotificationType supports() {
		return NotificationType.PAYMENT_UNKNOWN;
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

		String subject = "PayLink Payment Status Under Verification - " + reference;
		String body = switch (channel) {
			case SMS -> String.format(
					"PayLink: Hi %s, your payment of %s to %s is awaiting final confirmation. Ref: %s. Do not retry yet.",
					customer, amount, biller, reference
			);
			case PUSH -> String.format(
					"Payment of %s to %s is being verified with the biller (Ref: %s).",
					amount, biller, reference
			);
			case EMAIL -> String.format(
					"Hello %s,%n%nYour PayLink payment of %s to %s did not receive an immediate confirmation and is currently under verification.%n"
							+ "Payment Reference: %s%n"
							+ "Funds remain securely held while we re-check the status with the biller. Please do not submit a duplicate payment.",
					customer, amount, biller, reference
			);
		};
		return new RenderedNotificationMessage(CODE, subject, body);
	}
}
