
package com.paylink.paylink.payment;

import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.payment.entity.PaymentAttempt;
import com.paylink.paylink.payment.repository.PaymentAttemptRepository;
import com.paylink.paylink.payment.service.PaymentAttemptResult;
import com.paylink.paylink.payment.service.PaymentAttemptService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentAttemptServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-17T13:00:00Z");

    @Mock
    private UserRepository userRepository;

    @Mock
    private PaymentAttemptRepository attemptRepository;

    private PaymentAttemptService attemptService;
    private User user;
    private UUID customerId;

    @BeforeEach
    void setUp() {
        customerId = UUID.randomUUID();
        user = new User();

        attemptService = new PaymentAttemptService(
                userRepository,
                attemptRepository,
                5,
                60,
                10,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        when(userRepository.findByIdForUpdate(customerId))
                .thenReturn(Optional.of(user));

        lenient().when(attemptRepository.existsByCustomerIdAndIdempotencyKey(
        eq(customerId), anyString()))
        .thenReturn(false);
    }

    @Test
    void recordsAttemptWhenBelowLimit() {
        when(attemptRepository.countRecentAttempts(eq(customerId), any()))
                .thenReturn(0L);

        PaymentAttemptResult result =
                attemptService.registerAttempt(customerId, "key-1");

        assertThat(result).isEqualTo(PaymentAttemptResult.RECORDED);
        verify(attemptRepository).save(any(PaymentAttempt.class));
    }

    @Test
    void blocksAccountWhenAttemptLimitIsExceeded() {
        when(attemptRepository.countRecentAttempts(eq(customerId), any()))
                .thenReturn(5L);

        PaymentAttemptResult result =
                attemptService.registerAttempt(customerId, "key-6");

        assertThat(result).isEqualTo(PaymentAttemptResult.BLOCKED);
        assertThat(user.getFraudBlockedUntil())
                .isEqualTo(NOW.plusSeconds(600));

        verify(attemptRepository).save(any(PaymentAttempt.class));
        verify(userRepository).save(user);
    }

    @Test
    void doesNotRecordDuplicateIdempotencyKey() {
        when(attemptRepository.existsByCustomerIdAndIdempotencyKey(
                customerId, "key-1"))
                .thenReturn(true);

        PaymentAttemptResult result =
                attemptService.registerAttempt(customerId, "key-1");

        assertThat(result).isEqualTo(PaymentAttemptResult.DUPLICATE);
        verify(attemptRepository, never()).save(any(PaymentAttempt.class));
    }

    @Test
    void rejectsAttemptWhileAccountIsBlocked() {
        user.setFraudBlockedUntil(NOW.plusSeconds(300));

        PaymentAttemptResult result =
                attemptService.registerAttempt(customerId, "key-7");

        assertThat(result).isEqualTo(PaymentAttemptResult.BLOCKED);
        verify(attemptRepository, never()).save(any(PaymentAttempt.class));
    }

    @Test
    void clearsExpiredBlockAndAllowsNewAttempt() {
        user.setFraudBlockedUntil(NOW.minusSeconds(1));

        when(attemptRepository.countRecentAttempts(eq(customerId), any()))
                .thenReturn(0L);

        PaymentAttemptResult result =
                attemptService.registerAttempt(customerId, "key-8");

        assertThat(result).isEqualTo(PaymentAttemptResult.RECORDED);
        assertThat(user.getFraudBlockedUntil()).isNull();
    }
}
