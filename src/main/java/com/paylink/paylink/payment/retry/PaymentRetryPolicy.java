package com.paylink.paylink.payment.retry;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

/**
 * Bounded retry schedule for UNKNOWN payments (NFR-3: retries at 1, 5, and 15 minutes; max 3 retries).
 */
@Component
public class PaymentRetryPolicy {

	private final List<Long> delaysMinutes;
	private final int maxAttempts;
	private final long leaseSeconds;

	@Autowired
	public PaymentRetryPolicy(
			@Value("${paylink.payment.retry.delays-minutes:1,5,15}") String delaysMinutesProperty,
			@Value("${paylink.payment.retry.max-attempts:3}") int maxAttempts,
			@Value("${paylink.payment.retry.lease-seconds:30}") long leaseSeconds
	) {
		this(parseDelays(delaysMinutesProperty), maxAttempts, leaseSeconds);
	}

	public PaymentRetryPolicy(List<Long> delaysMinutes, int maxAttempts, long leaseSeconds) {
		if (delaysMinutes == null || delaysMinutes.isEmpty()) {
			throw new IllegalArgumentException("At least one retry delay is required");
		}
		if (maxAttempts <= 0) {
			throw new IllegalArgumentException("maxAttempts must be positive");
		}
		if (leaseSeconds <= 0) {
			throw new IllegalArgumentException("leaseSeconds must be positive");
		}
		this.delaysMinutes = List.copyOf(delaysMinutes);
		this.maxAttempts = maxAttempts;
		this.leaseSeconds = leaseSeconds;
	}

	public static PaymentRetryPolicy defaultPolicy() {
		return new PaymentRetryPolicy(List.of(1L, 5L, 15L), 3, 30L);
	}

	public int getMaxAttempts() {
		return maxAttempts;
	}

	public long getLeaseSeconds() {
		return leaseSeconds;
	}

	public List<Long> getDelaysMinutes() {
		return delaysMinutes;
	}

	/**
	 * Returns the initial retry timestamp when a payment first enters UNKNOWN (1 minute by default).
	 */
	public Instant initialRetryTime(Instant timedOutAt) {
		return timedOutAt.plus(delaysMinutes.get(0), ChronoUnit.MINUTES);
	}

	/**
	 * Computes the next retry timestamp after {@code completedRetryCount} retries have been executed,
	 * or {@code null} if {@code completedRetryCount >= maxAttempts}.
	 */
	public Instant nextRetryTime(int completedRetryCount, Instant now) {
		if (completedRetryCount >= maxAttempts) {
			return null;
		}
		int index = Math.min(completedRetryCount, delaysMinutes.size() - 1);
		return now.plus(delaysMinutes.get(index), ChronoUnit.MINUTES);
	}

	private static List<Long> parseDelays(String property) {
		if (property == null || property.isBlank()) {
			return List.of(1L, 5L, 15L);
		}
		return Arrays.stream(property.split(","))
				.map(String::trim)
				.filter(s -> !s.isEmpty())
				.map(Long::parseLong)
				.toList();
	}
}
