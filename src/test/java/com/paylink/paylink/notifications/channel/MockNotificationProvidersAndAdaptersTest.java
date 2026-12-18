package com.paylink.paylink.notifications.channel;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.notifications.config.NotificationProperties;
import com.paylink.paylink.notifications.entity.NotificationChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MockNotificationProvidersAndAdaptersTest {

	private MockSmsProvider smsProvider;
	private MockEmailProvider emailProvider;
	private MockPushProvider pushProvider;
	private NotificationChannelAdapterFactory adapterFactory;

	@BeforeEach
	void setUp() {
		NotificationProperties properties = new NotificationProperties();
		smsProvider = new MockSmsProvider(properties);
		emailProvider = new MockEmailProvider(properties);
		pushProvider = new MockPushProvider(properties);
		adapterFactory = new NotificationChannelAdapterFactory(List.of(
				new SmsNotificationAdapter(smsProvider),
				new EmailNotificationAdapter(emailProvider),
				new PushNotificationAdapter(pushProvider)
		));
	}

	@Test
	void smsAdapterDispatchesThroughMockSmsProvider() {
		NotificationChannelAdapter adapter = adapterFactory.forChannel(NotificationChannel.SMS);
		ProviderDeliveryOutcome outcome = adapter.deliver(new NotificationChannelRequest(
				UUID.randomUUID(), UUID.randomUUID(), "PAY-1", "01012345678", "Subject", "SMS Body"
		));

		assertThat(outcome.delivered()).isTrue();
		assertThat(outcome.providerMessageId()).startsWith("MOCK-SMS-");
		assertThat(smsProvider.getSentMessages()).hasSize(1);
		assertThat(smsProvider.getSentMessages().getFirst().paymentReference()).isEqualTo("PAY-1");
	}

	@Test
	void emailAdapterDispatchesThroughMockEmailProvider() {
		NotificationChannelAdapter adapter = adapterFactory.forChannel(NotificationChannel.EMAIL);
		ProviderDeliveryOutcome outcome = adapter.deliver(new NotificationChannelRequest(
				UUID.randomUUID(), UUID.randomUUID(), "PAY-2", "user@paylink.eg", "Receipt", "Email Body"
		));

		assertThat(outcome.delivered()).isTrue();
		assertThat(outcome.providerMessageId()).startsWith("MOCK-EMAIL-");
		assertThat(emailProvider.getSentMessages()).hasSize(1);
		assertThat(emailProvider.getSentMessages().getFirst().subject()).isEqualTo("Receipt");
	}

	@Test
	void pushAdapterDispatchesThroughMockPushProvider() {
		UUID customerId = UUID.randomUUID();
		NotificationChannelAdapter adapter = adapterFactory.forChannel(NotificationChannel.PUSH);
		ProviderDeliveryOutcome outcome = adapter.deliver(new NotificationChannelRequest(
				UUID.randomUUID(), customerId, "PAY-3", "push:" + customerId, "Title", "Push Body"
		));

		assertThat(outcome.delivered()).isTrue();
		assertThat(outcome.providerMessageId()).startsWith("MOCK-PUSH-");
		assertThat(pushProvider.getSentMessages()).hasSize(1);
		assertThat(pushProvider.getSentMessages().getFirst().customerId()).isEqualTo(customerId);
	}

	@Test
	void mockProvidersReturnControlledFailureWhenRecipientTriggersFailureMarker() {
		ProviderDeliveryOutcome smsFail = smsProvider.sendSms("010-fail.mock", "msg", "PAY-F1");
		ProviderDeliveryOutcome emailFail = emailProvider.sendEmail("user@fail.mock.eg", "sub", "msg", "PAY-F2");
		ProviderDeliveryOutcome pushFail = pushProvider.sendPush(UUID.randomUUID(), "push:fail.mock", "t", "msg", "PAY-F3");

		assertThat(smsFail.delivered()).isFalse();
		assertThat(smsFail.permanentFailure()).isFalse();
		assertThat(smsFail.errorMessage()).containsIgnoringCase("mock").contains("failure");
		assertThat(emailFail.delivered()).isFalse();
		assertThat(emailFail.permanentFailure()).isFalse();
		assertThat(pushFail.delivered()).isFalse();
		assertThat(pushFail.permanentFailure()).isFalse();

		ProviderDeliveryOutcome permanentEmailFail = emailProvider.sendEmail("bad-email-no-at", "sub", "msg", "PAY-P1");
		ProviderDeliveryOutcome permanentSmsFail = smsProvider.sendSms("010-invalid.mock", "msg", "PAY-P2");
		ProviderDeliveryOutcome permanentPushFail = pushProvider.sendPush(UUID.randomUUID(), "push:invalid.mock", "t", "msg", "PAY-P3");
		assertThat(permanentEmailFail.permanentFailure()).isTrue();
		assertThat(permanentSmsFail.permanentFailure()).isTrue();
		assertThat(permanentPushFail.permanentFailure()).isTrue();
	}

	@Test
	void adapterFactoryRejectsNullOrDuplicateAdapters() {
		assertThatThrownBy(() -> adapterFactory.forChannel(null))
				.isInstanceOf(InvalidOperationException.class);

		assertThatThrownBy(() -> new NotificationChannelAdapterFactory(List.of(
				new SmsNotificationAdapter(smsProvider),
				new SmsNotificationAdapter(smsProvider)
		))).isInstanceOf(IllegalStateException.class);
	}
}
