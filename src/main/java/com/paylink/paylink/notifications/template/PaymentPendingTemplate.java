package com.paylink.paylink.notifications.template;

import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationType;
import org.springframework.stereotype.Component;

import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeAmountWithCurrency;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeBillerName;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeCustomerName;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeReference;

/**
 * Reusable notification template for asynchronous pending bill payments.
 */
@Component
public class PaymentPendingTemplate implements NotificationTemplate {

	public static final String CODE = "PAYMENT_PENDING_V1";

	@Override
	public NotificationType supports() {
		return NotificationType.PAYMENT_PENDING;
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

		String subject = "PayLink Payment Pending Confirmation - " + reference;
		String body = switch (channel) {
			case SMS -> String.format(
					"PayLink: Hi %s, your payment of %s to %s is pending biller confirmation. Ref: %s.",
					customer, amount, biller, reference
			);
			case PUSH -> String.format(
					"Payment of %s to %s is pending confirmation (Ref: %s).",
					amount, biller, reference
			);
			case EMAIL -> String.format(
					"Hello %s,%n%nYour PayLink payment of %s to %s has been submitted and is pending confirmation from the biller.%n"
							+ "Payment Reference: %s%n"
							+ "Your funds remain safely held while we await the final result.",
					customer, amount, biller, reference
			);
		};
		return new RenderedNotificationMessage(CODE, subject, body);
	}
}
