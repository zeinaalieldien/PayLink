package com.paylink.paylink.events.config;

import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.DefaultJacksonJavaTypeMapper;
import org.springframework.amqp.support.converter.JacksonJavaTypeMapper;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Declares durable RabbitMQ exchanges, queues, dead-letter queues, JSON message converter,
 * and manual-acknowledgment listener container factory.
 */
@Configuration
@EnableRabbit
@EnableConfigurationProperties(EventMessagingProperties.class)
@ConditionalOnProperty(name = "paylink.events.rabbitmq.enabled", havingValue = "true", matchIfMissing = true)
public class RabbitEventTopologyConfig {

	@Bean
	public TopicExchange paylinkEventsExchange(EventMessagingProperties props) {
		return new TopicExchange(props.getRabbitmq().getExchange(), true, false);
	}

	@Bean
	public DirectExchange paylinkDeadLetterExchange(EventMessagingProperties props) {
		return new DirectExchange(props.getRabbitmq().getDeadLetterExchange(), true, false);
	}

	@Bean
	public Queue notificationsQueue(EventMessagingProperties props) {
		return QueueBuilder.durable(props.getRabbitmq().getNotificationsQueue())
				.deadLetterExchange(props.getRabbitmq().getDeadLetterExchange())
				.deadLetterRoutingKey(EventTopologyConstants.NOTIFICATIONS_DLQ_ROUTING_KEY)
				.build();
	}

	@Bean
	public Queue notificationsDeadLetterQueue(EventMessagingProperties props) {
		return QueueBuilder.durable(props.getRabbitmq().getNotificationsDlq()).build();
	}

	@Bean
	public Queue reconciliationQueue(EventMessagingProperties props) {
		return QueueBuilder.durable(props.getRabbitmq().getReconciliationQueue())
				.deadLetterExchange(props.getRabbitmq().getDeadLetterExchange())
				.deadLetterRoutingKey(EventTopologyConstants.RECONCILIATION_DLQ_ROUTING_KEY)
				.build();
	}

	@Bean
	public Queue reconciliationDeadLetterQueue(EventMessagingProperties props) {
		return QueueBuilder.durable(props.getRabbitmq().getReconciliationDlq()).build();
	}

	@Bean
	public Binding notificationsPaymentCompletedBinding(Queue notificationsQueue, TopicExchange paylinkEventsExchange) {
		return BindingBuilder.bind(notificationsQueue)
				.to(paylinkEventsExchange)
				.with(EventTopologyConstants.ROUTING_PAYMENT_COMPLETED);
	}

	@Bean
	public Binding notificationsPaymentFailedBinding(Queue notificationsQueue, TopicExchange paylinkEventsExchange) {
		return BindingBuilder.bind(notificationsQueue)
				.to(paylinkEventsExchange)
				.with(EventTopologyConstants.ROUTING_PAYMENT_FAILED);
	}

	@Bean
	public Binding notificationsPaymentStatusChangedBinding(Queue notificationsQueue, TopicExchange paylinkEventsExchange) {
		return BindingBuilder.bind(notificationsQueue)
				.to(paylinkEventsExchange)
				.with(EventTopologyConstants.ROUTING_PAYMENT_STATUS_CHANGED);
	}

	@Bean
	public Binding notificationsRequestedBinding(Queue notificationsQueue, TopicExchange paylinkEventsExchange) {
		return BindingBuilder.bind(notificationsQueue)
				.to(paylinkEventsExchange)
				.with(EventTopologyConstants.ROUTING_NOTIFICATION_REQUESTED);
	}

	@Bean
	public Binding notificationsDlqBinding(Queue notificationsDeadLetterQueue, DirectExchange paylinkDeadLetterExchange) {
		return BindingBuilder.bind(notificationsDeadLetterQueue)
				.to(paylinkDeadLetterExchange)
				.with(EventTopologyConstants.NOTIFICATIONS_DLQ_ROUTING_KEY);
	}

	@Bean
	public Binding reconciliationSettlementReceivedBinding(Queue reconciliationQueue, TopicExchange paylinkEventsExchange) {
		return BindingBuilder.bind(reconciliationQueue)
				.to(paylinkEventsExchange)
				.with(EventTopologyConstants.ROUTING_SETTLEMENT_RECEIVED);
	}

	@Bean
	public Binding reconciliationPaymentCompletedBinding(Queue reconciliationQueue, TopicExchange paylinkEventsExchange) {
		return BindingBuilder.bind(reconciliationQueue)
				.to(paylinkEventsExchange)
				.with(EventTopologyConstants.ROUTING_PAYMENT_COMPLETED);
	}

	@Bean
	public Binding reconciliationPaymentFailedBinding(Queue reconciliationQueue, TopicExchange paylinkEventsExchange) {
		return BindingBuilder.bind(reconciliationQueue)
				.to(paylinkEventsExchange)
				.with(EventTopologyConstants.ROUTING_PAYMENT_FAILED);
	}

	@Bean
	public Binding reconciliationDlqBinding(Queue reconciliationDeadLetterQueue, DirectExchange paylinkDeadLetterExchange) {
		return BindingBuilder.bind(reconciliationDeadLetterQueue)
				.to(paylinkDeadLetterExchange)
				.with(EventTopologyConstants.RECONCILIATION_DLQ_ROUTING_KEY);
	}

	@Bean
	public JacksonJsonMessageConverter jacksonJsonMessageConverter(JsonMapper jsonMapper) {
		JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter(jsonMapper);
		DefaultJacksonJavaTypeMapper typeMapper = new DefaultJacksonJavaTypeMapper();
		typeMapper.setTypePrecedence(JacksonJavaTypeMapper.TypePrecedence.TYPE_ID);
		typeMapper.addTrustedPackages(
				"com.paylink.paylink.events.model",
				"com.paylink.paylink.payment.event"
		);
		converter.setJavaTypeMapper(typeMapper);
		return converter;
	}

	@Bean
	public RabbitTemplate paylinkRabbitTemplate(
			ConnectionFactory connectionFactory,
			JacksonJsonMessageConverter messageConverter
	) {
		RabbitTemplate template = new RabbitTemplate(connectionFactory);
		template.setMessageConverter(messageConverter);
		template.addBeforePublishPostProcessors(message -> {
			message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
			return message;
		});
		return template;
	}

	@Bean("paylinkRabbitListenerContainerFactory")
	public SimpleRabbitListenerContainerFactory paylinkRabbitListenerContainerFactory(
			ConnectionFactory connectionFactory,
			JacksonJsonMessageConverter messageConverter
	) {
		SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
		factory.setConnectionFactory(connectionFactory);
		factory.setMessageConverter(messageConverter);
		factory.setAcknowledgeMode(AcknowledgeMode.MANUAL);
		factory.setDefaultRequeueRejected(false);
		return factory;
	}
}
