package com.paylink.paylink.billers.aquaco.mock;

import com.paylink.paylink.billers.aquaco.mock.AquaCoMockDtos.BillInquiryResponse;
import com.paylink.paylink.billers.aquaco.mock.AquaCoMockDtos.PaymentResponse;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Business logic of the AquaCo (water) MOCK. No real provider, no database: data lives in memory.
 *
 * AquaCo is slow: every request that passes basic field validation waits 2-4 seconds (configurable).
 * Malformed requests are rejected immediately, before the wait.
 */
@Service
@ConditionalOnProperty(prefix = "paylink.mock.aquaco", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AquaCoMockService {

    public static final String CURRENCY = "EGP";
    public static final String RESULT_OK = "OK";

    /** Payments for this subscriber are always refused (AQ-3003). */
    public static final String REFUSED_SUBSCRIBER = "5999999901";
    /** Payments for this subscriber always fail with an internal error (AQ-9000). */
    public static final String INTERNAL_ERROR_SUBSCRIBER = "5999999902";

    private static final Pattern SUBSCRIBER_FORMAT = Pattern.compile("\\d{10}");
    private static final int MAX_REFERENCE_LENGTH = 64;

    private record Subscriber(String name, BigDecimal outstanding, String billingMonth) {
    }

    private record StoredPayment(String subscriberNo, BigDecimal amount, PaymentResponse response) {
    }

    private final Map<String, Subscriber> subscribers = Map.of(
            "5000000001", new Subscriber("Hoda Mahmoud", new BigDecimal("120.00"), "2026-11"),
            "5000000002", new Subscriber("Omar Fathy", new BigDecimal("75.50"), "2026-11"),
            "5000000003", new Subscriber("Salma Nabil", new BigDecimal("410.25"), "2026-11"),
            REFUSED_SUBSCRIBER, new Subscriber("Scenario: Payment Refused", new BigDecimal("100.00"), "2026-11"),
            INTERNAL_ERROR_SUBSCRIBER, new Subscriber("Scenario: Internal Error", new BigDecimal("100.00"), "2026-11"));

    private final Map<String, StoredPayment> paymentsByReference = new ConcurrentHashMap<>();
    private final LongSupplier delaySupplier;
    private final LongConsumer sleeper;

    @Autowired
    public AquaCoMockService(
            @Value("${paylink.mock.aquaco.min-delay-ms:2000}") long minDelayMs,
            @Value("${paylink.mock.aquaco.max-delay-ms:4000}") long maxDelayMs) {
        this(randomDelay(minDelayMs, maxDelayMs), AquaCoMockService::sleepMillis);
    }

    /** Used by tests: choose the delay and capture it instead of really waiting. */
    AquaCoMockService(LongSupplier delaySupplier, LongConsumer sleeper) {
        this.delaySupplier = delaySupplier;
        this.sleeper = sleeper;
    }

    /** A supplier of random delays between min and max milliseconds (both included). */
    static LongSupplier randomDelay(long minDelayMs, long maxDelayMs) {
        if (minDelayMs < 0 || maxDelayMs < minDelayMs) {
            throw new IllegalArgumentException("AquaCo delay must satisfy 0 <= min <= max");
        }
        return () -> ThreadLocalRandom.current().nextLong(minDelayMs, maxDelayMs + 1);
    }

    public BillInquiryResponse inquireBill(String subscriberNo) {
        requireSubscriberNumber(subscriberNo);
        simulateAquaCoDelay();

        Subscriber subscriber = findSubscriber(subscriberNo);
        return new BillInquiryResponse(subscriberNo, subscriber.name(), subscriber.outstanding(),
                CURRENCY, subscriber.billingMonth());
    }

    public PaymentResponse payBill(String subscriberNo, String paymentAmount, String paymentRef) {
        requireSubscriberNumber(subscriberNo);
        requirePaymentRef(paymentRef);
        BigDecimal amount = parseAmount(paymentAmount);
        simulateAquaCoDelay();

        Subscriber subscriber = findSubscriber(subscriberNo);

        StoredPayment existing = paymentsByReference.get(paymentRef);
        if (existing != null) {
            return replayOrReject(existing, subscriberNo, amount);
        }

        if (REFUSED_SUBSCRIBER.equals(subscriberNo)) {
            throw new AquaCoMockException(AquaCoErrorCode.PAYMENT_REFUSED,
                    "Payment refused: subscriber account is suspended");
        }
        if (INTERNAL_ERROR_SUBSCRIBER.equals(subscriberNo)) {
            throw new AquaCoMockException(AquaCoErrorCode.INTERNAL_ERROR, "AquaCo internal error");
        }
        if (amount.compareTo(subscriber.outstanding()) > 0) {
            throw new AquaCoMockException(AquaCoErrorCode.AMOUNT_EXCEEDS_BILL,
                    "Payment exceeds outstanding amount");
        }

        PaymentResponse response = new PaymentResponse(RESULT_OK,
                "AQ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), paymentRef, amount);
        StoredPayment raced = paymentsByReference.putIfAbsent(paymentRef,
                new StoredPayment(subscriberNo, amount, response));
        return raced == null ? response : replayOrReject(raced, subscriberNo, amount);
    }

    private PaymentResponse replayOrReject(StoredPayment existing, String subscriberNo, BigDecimal amount) {
        if (existing.subscriberNo().equals(subscriberNo) && existing.amount().compareTo(amount) == 0) {
            return existing.response();
        }
        throw new AquaCoMockException(AquaCoErrorCode.REFERENCE_REUSED,
                "PaymentRef was already used with different details");
    }

    private Subscriber findSubscriber(String subscriberNo) {
        Subscriber subscriber = subscribers.get(subscriberNo);
        if (subscriber == null) {
            throw new AquaCoMockException(AquaCoErrorCode.SUBSCRIBER_NOT_FOUND,
                    "Subscriber " + subscriberNo + " was not found");
        }
        return subscriber;
    }

    private void requireSubscriberNumber(String subscriberNo) {
        if (subscriberNo == null || subscriberNo.isBlank()) {
            throw new AquaCoMockException(AquaCoErrorCode.INVALID_FIELD, "SubscriberNo is required");
        }
        if (!SUBSCRIBER_FORMAT.matcher(subscriberNo).matches()) {
            throw new AquaCoMockException(AquaCoErrorCode.INVALID_FIELD, "SubscriberNo must be exactly 10 digits");
        }
    }

    private void requirePaymentRef(String paymentRef) {
        if (paymentRef == null || paymentRef.isBlank()) {
            throw new AquaCoMockException(AquaCoErrorCode.INVALID_FIELD, "PaymentRef is required");
        }
        if (paymentRef.length() > MAX_REFERENCE_LENGTH) {
            throw new AquaCoMockException(AquaCoErrorCode.INVALID_FIELD,
                    "PaymentRef must be at most " + MAX_REFERENCE_LENGTH + " characters");
        }
    }

    private BigDecimal parseAmount(String paymentAmount) {
        if (paymentAmount == null || paymentAmount.isBlank()) {
            throw new AquaCoMockException(AquaCoErrorCode.INVALID_FIELD, "PaymentAmount is required");
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(paymentAmount.trim());
        } catch (NumberFormatException e) {
            throw invalidAmount();
        }
        if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw invalidAmount();
        }
        return amount.setScale(2);
    }

    private static AquaCoMockException invalidAmount() {
        return new AquaCoMockException(AquaCoErrorCode.INVALID_AMOUNT,
                "PaymentAmount must be greater than zero with at most 2 decimal places");
    }

    private void simulateAquaCoDelay() {
        sleeper.accept(delaySupplier.getAsLong());
    }

    private static void sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
