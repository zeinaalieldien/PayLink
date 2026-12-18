package com.paylink.paylink.notifications.template;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import com.paylink.paylink.notifications.entity.NotificationType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationTemplateRendererTest {

	private NotificationTemplateRenderer renderer;

	@BeforeEach
	void setUp() {
		renderer = new NotificationTemplateRenderer(List.of(
				new PaymentCompletedTemplate(),
				new PaymentFailedTemplate(),
				new PaymentPendingTemplate(),
				new PaymentUnknownTemplate()
		));
	}

	@Test
	void rendersCompletedTemplatesAcrossAllChannelsWithDynamicValues() {
		NotificationTemplateData data = new NotificationTemplateData(
				"Salma Mohamed",
				"PAY-ELEC-1001",
				"ElectroCo",
				new BigDecimal("150.5"),
				"EGP",
				null
		);

		RenderedNotificationMessage sms = renderer.render(NotificationType.PAYMENT_COMPLETED, NotificationChannel.SMS, data);
		RenderedNotificationMessage email = renderer.render(NotificationType.PAYMENT_COMPLETED, NotificationChannel.EMAIL, data);
		RenderedNotificationMessage push = renderer.render(NotificationType.PAYMENT_COMPLETED, NotificationChannel.PUSH, data);

		assertThat(sms.templateCode()).isEqualTo(PaymentCompletedTemplate.CODE);
		assertThat(sms.body()).contains("Salma Mohamed", "150.50 EGP", "ElectroCo", "PAY-ELEC-1001");

		assertThat(email.subject()).contains("PAY-ELEC-1001");
		assertThat(email.body()).contains("Salma Mohamed", "150.50 EGP", "ElectroCo", "PAY-ELEC-1001");

		assertThat(push.body()).contains("150.50 EGP", "ElectroCo", "PAY-ELEC-1001");
	}

	@Test
	void rendersFailedTemplateIncludingFailureReason() {
		NotificationTemplateData data = new NotificationTemplateData(
				"Zeina Ali",
				"PAY-WATER-2002",
				"AquaCo",
				new BigDecimal("85.00"),
				"EGP",
				"Invalid meter account"
		);

		RenderedNotificationMessage email = renderer.render(NotificationType.PAYMENT_FAILED, NotificationChannel.EMAIL, data);
		RenderedNotificationMessage sms = renderer.render(NotificationType.PAYMENT_FAILED, NotificationChannel.SMS, data);

		assertThat(email.templateCode()).isEqualTo(PaymentFailedTemplate.CODE);
		assertThat(email.subject()).contains("Failed", "PAY-WATER-2002");
		assertThat(email.body()).contains("Zeina Ali", "85.00 EGP", "AquaCo", "Invalid meter account", "released");
		assertThat(sms.body()).contains("Invalid meter account", "PAY-WATER-2002");
	}

	@Test
	void rendersPendingAndUnknownTemplatesWithNullSafeFallbacks() {
		NotificationTemplateData sparse = new NotificationTemplateData(
				null,
				"PAY-TOPUP-3003",
				"TopUpNet",
				new BigDecimal("25.00"),
				null,
				null
		);

		RenderedNotificationMessage pending = renderer.render(NotificationType.PAYMENT_PENDING, NotificationChannel.EMAIL, sparse);
		RenderedNotificationMessage unknown = renderer.render(NotificationType.PAYMENT_UNKNOWN, NotificationChannel.SMS, sparse);

		assertThat(pending.templateCode()).isEqualTo(PaymentPendingTemplate.CODE);
		assertThat(pending.body()).contains("Valued Customer", "25.00 EGP", "TopUpNet", "PAY-TOPUP-3003");
		assertThat(pending.body()).doesNotContain("null");

		assertThat(unknown.templateCode()).isEqualTo(PaymentUnknownTemplate.CODE);
		assertThat(unknown.body()).contains("Valued Customer", "25.00 EGP", "PAY-TOPUP-3003", "Do not retry");
		assertThat(unknown.body()).doesNotContain("null");
	}

	@Test
	void rejectsDuplicateTemplatesAndMissingTemplateType() {
		assertThatThrownBy(() -> new NotificationTemplateRenderer(List.of(
				new PaymentCompletedTemplate(),
				new PaymentCompletedTemplate()
		))).isInstanceOf(IllegalStateException.class);

		NotificationTemplateRenderer partial = new NotificationTemplateRenderer(List.of(new PaymentCompletedTemplate()));
		assertThatThrownBy(() -> partial.render(
				NotificationType.PAYMENT_FAILED,
				NotificationChannel.SMS,
				new NotificationTemplateData("A", "REF", "Biller", BigDecimal.TEN, "EGP", "err")
		)).isInstanceOf(InvalidOperationException.class);
	}
}
