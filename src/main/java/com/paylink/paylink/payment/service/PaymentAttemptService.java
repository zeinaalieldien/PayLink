package com.paylink.paylink.payment.service;

import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.payment.entity.PaymentAttempt;
import com.paylink.paylink.payment.repository.PaymentAttemptRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class PaymentAttemptService {

    private final UserRepository userRepository;
    private final PaymentAttemptRepository attemptRepository;
    private final int maxAttempts;
    private final int windowSeconds;
    private final int blockMinutes;
    private final Clock clock;

    @Autowired
    public PaymentAttemptService(
            UserRepository userRepository,
            PaymentAttemptRepository attemptRepository,
            @Value("${paylink.payment.fraud.max-attempts:5}") int maxAttempts,
            @Value("${paylink.payment.fraud.window-seconds:60}") int windowSeconds,
            @Value("${paylink.payment.fraud.block-minutes:10}") int blockMinutes
    ) {
        this(userRepository, attemptRepository, maxAttempts, windowSeconds,
                blockMinutes, Clock.systemUTC());
    }

    public PaymentAttemptService(
            UserRepository userRepository,
            PaymentAttemptRepository attemptRepository,
            int maxAttempts,
            int windowSeconds,
            int blockMinutes,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.attemptRepository = attemptRepository;
        this.maxAttempts = maxAttempts;
        this.windowSeconds = windowSeconds;
        this.blockMinutes = blockMinutes;
        this.clock = clock;
    }

    @Transactional
    public PaymentAttemptResult registerAttempt(UUID customerId, String idempotencyKey) {

        User user = userRepository.findByIdForUpdate(customerId)
                .orElseThrow(() -> new IllegalArgumentException("Customer not found"));

        Instant now = clock.instant();

        // Check whether the account is already blocked.
        if (user.getFraudBlockedUntil() != null) {
            if (user.getFraudBlockedUntil().isAfter(now)) {
                return PaymentAttemptResult.BLOCKED;
            }

            // The previous block has expired.
            user.setFraudBlockedUntil(null);
        }

        // A repeated idempotency key is not a new attempt.
        if (attemptRepository.existsByCustomerIdAndIdempotencyKey(
                customerId, idempotencyKey)) {
            return PaymentAttemptResult.DUPLICATE;
        }

        Instant cutoff = now.minus(windowSeconds, ChronoUnit.SECONDS);

        long recentAttempts = attemptRepository.countRecentAttempts(customerId, cutoff);

        // Record this new attempt.
        PaymentAttempt attempt = new PaymentAttempt(customerId, idempotencyKey, now);
        attemptRepository.save(attempt);

        // The sixth attempt blocks the account.
        if (recentAttempts >= maxAttempts) {
            user.setFraudBlockedUntil(now.plus(blockMinutes, ChronoUnit.MINUTES));
            userRepository.save(user);
            return PaymentAttemptResult.BLOCKED;
        }

        userRepository.save(user);
        return PaymentAttemptResult.RECORDED;
    }
}