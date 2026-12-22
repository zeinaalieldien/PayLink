package com.paylink.paylink.notifications.template;

import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationType;
import org.springframework.stereotype.Component;

import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeAmountWithCurrency;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeBillerName;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeCustomerName;
import static com.paylink.paylink.notifications.template.NotificationTemplateSupport.safeReference;

/**
 * Reusable notification template for successfully completed bill payments.
 */
@Component
public class PaymentCompletedTemplate implements NotificationTemplate {

	public static final String CODE = "PAYMENT_COMPLETED_V1";

	@Override
	public NotificationType supports() {
		return NotificationType.PAYMENT_COMPLETED;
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

		String subject = "PayLink Payment Confirmed - " + reference;
		String body = switch (channel) {
			case SMS -> String.format(
					"PayLink: Hi %s, your payment of %s to %s is completed. Ref: %s.",
					customer, amount, biller, reference
			);
			case PUSH -> String.format(
					"Payment of %s to %s succeeded (Ref: %s).",
					amount, biller, reference
			);
			case EMAIL -> String.format(
					"Hello %s,%n%nYour PayLink payment of %s to %s has been completed successfully.%n"
							+ "Payment Reference: %s%n%nThank you for using PayLink.",
					customer, amount, biller, reference
			);
		};
		return new RenderedNotificationMessage(CODE, subject, body);
	}
}
