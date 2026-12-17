package com.paylink.paylink.payment.fraud;

import com.paylink.paylink.payment.repository.PaymentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Rejects rapid bursts of payment attempts by the same customer within a short window.
 */
@Component
public class VelocityFraudRule implements FraudCheckRule {

	private final PaymentRepository paymentRepository;
	private final int maxPaymentsInWindow;
	private final int windowMinutes;
	private final Clock clock;

	@Autowired
	public VelocityFraudRule(
			PaymentRepository paymentRepository,
			@Value("${paylink.payment.fraud.max-payments-per-window:5}") int maxPaymentsInWindow,
			@Value("${paylink.payment.fraud.window-minutes:1}") int windowMinutes
	) {
		this(paymentRepository, maxPaymentsInWindow, windowMinutes, Clock.systemUTC());
	}

	public VelocityFraudRule(
			PaymentRepository paymentRepository,
			int maxPaymentsInWindow,
			int windowMinutes,
			Clock clock
	) {
		this.paymentRepository = paymentRepository;
		this.maxPaymentsInWindow = maxPaymentsInWindow;
		this.windowMinutes = windowMinutes;
		this.clock = clock;
	}

	@Override
	public String ruleName() {
		return "VELOCITY_LIMIT";
	}

	@Override
	public void evaluate(FraudCheckContext context) {
		Instant cutoff = clock.instant().minus(windowMinutes, ChronoUnit.MINUTES);
		long recentCount = paymentRepository.countByCustomerIdAndCreatedAtAfter(context.customerId(), cutoff);
		if (recentCount >= maxPaymentsInWindow) {
			throw new FraudCheckException(
					"Too many payment attempts in the last " + windowMinutes + " minute(s)"
			);
		}
	}
}
