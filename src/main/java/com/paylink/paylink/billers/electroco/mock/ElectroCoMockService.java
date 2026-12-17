package com.paylink.paylink.billers.electroco.mock;

import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.BillInquiryResponse;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentRequest;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongConsumer;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Business logic of the ElectroCo mock. No real provider, no database: data lives in memory.
 *
 * Normal meters answer immediately. Special "scenario" meters (99999901-99999903) trigger
 * controlled failures on PAYMENT only, so normal requests are never affected.
 */
@Service
@ConditionalOnProperty(prefix = "paylink.mock.electroco", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ElectroCoMockService {

    public static final String CURRENCY = "EGP";

    /** Payment on this meter fails with HTTP 500. */
    public static final String SERVER_ERROR_METER = "99999901";
    /** Payment on this meter is slow (default 12 s) and then succeeds. Simulates a timeout. */
    public static final String SLOW_RESPONSE_METER = "99999902";
    /** Payment on this meter is refused with HTTP 422. */
    public static final String REFUSED_METER = "99999903";

    private static final Pattern METER_FORMAT = Pattern.compile("\\d{8}");
    private static final int MAX_REFERENCE_LENGTH = 64;

    private record Customer(String name, BigDecimal amountDue, String period, String dueDate) {
    }

    private record StoredPayment(String meterNumber, BigDecimal amount, PaymentResponse response) {
    }

    private final Map<String, Customer> customers = Map.of(
            "10000001", new Customer("Ahmed Hassan", new BigDecimal("350.00"), "2026-11", "2026-12-31"),
            "10000002", new Customer("Mona Said", new BigDecimal("1250.75"), "2026-11", "2026-12-31"),
            "10000003", new Customer("Karim Adel", new BigDecimal("89.50"), "2026-11", "2026-12-31"),
            SERVER_ERROR_METER, new Customer("Scenario: Server Error", new BigDecimal("100.00"), "2026-11", "2026-12-31"),
            SLOW_RESPONSE_METER, new Customer("Scenario: Slow Response", new BigDecimal("100.00"), "2026-11", "2026-12-31"),
            REFUSED_METER, new Customer("Scenario: Payment Refused", new BigDecimal("100.00"), "2026-11", "2026-12-31"));

    private final Map<String, StoredPayment> paymentsByReference = new ConcurrentHashMap<>();
    private final long slowResponseDelayMs;
    private final LongConsumer sleeper;

    @Autowired
    public ElectroCoMockService(
            @Value("${paylink.mock.electroco.slow-response-delay-ms:12000}") long slowResponseDelayMs) {
        this(slowResponseDelayMs, ElectroCoMockService::sleepMillis);
    }

    /** Used by tests so the 12-second delay can be verified without really waiting. */
    ElectroCoMockService(long slowResponseDelayMs, LongConsumer sleeper) {
        this.slowResponseDelayMs = slowResponseDelayMs;
        this.sleeper = sleeper;
    }

    public BillInquiryResponse inquireBill(String meterNumber) {
        Customer customer = findCustomer(meterNumber);
        return new BillInquiryResponse(meterNumber, customer.name(), customer.amountDue(),
                CURRENCY, customer.period(), customer.dueDate());
    }

    public PaymentResponse pay(PaymentRequest request) {
        validate(request);

        StoredPayment existing = paymentsByReference.get(request.reference());
        if (existing != null) {
            return replayOrConflict(existing, request);
        }

        findCustomer(request.meterNumber());

        switch (request.meterNumber()) {
            case SERVER_ERROR_METER -> throw new ElectroCoMockException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "INTERNAL_ERROR", "ElectroCo is temporarily unable to process payments");
            case REFUSED_METER -> throw new ElectroCoMockException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "PAYMENT_REFUSED", "ElectroCo refused the payment for this meter");
            case SLOW_RESPONSE_METER -> sleeper.accept(slowResponseDelayMs);
            default -> {
                // normal meter: answer immediately
            }
        }

        PaymentResponse response = new PaymentResponse("PAID",
                "ELC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                request.reference(), request.meterNumber(), request.amount(), CURRENCY,
                Instant.now().toString());

        StoredPayment raced = paymentsByReference.putIfAbsent(request.reference(),
                new StoredPayment(request.meterNumber(), request.amount(), response));
        return raced == null ? response : replayOrConflict(raced, request);
    }

    /**
     * Lets PayLink re-query a payment by its reference (needed for payments left Unknown after a timeout).
     * For the slow meter the payment IS recorded even though the caller may have given up waiting.
     */
    public PaymentResponse getPayment(String reference) {
        StoredPayment stored = paymentsByReference.get(reference);
        if (stored == null) {
            throw new ElectroCoMockException(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND",
                    "No payment found for reference " + reference);
        }
        return stored.response();
    }

    private PaymentResponse replayOrConflict(StoredPayment existing, PaymentRequest request) {
        boolean sameRequest = existing.meterNumber().equals(request.meterNumber())
                && existing.amount().compareTo(request.amount()) == 0;
        if (!sameRequest) {
            throw new ElectroCoMockException(HttpStatus.CONFLICT, "REFERENCE_REUSED",
                    "Reference " + request.reference() + " was already used with different details");
        }
        return existing.response();
    }

    private Customer findCustomer(String meterNumber) {
        if (meterNumber == null || !METER_FORMAT.matcher(meterNumber).matches()) {
            throw new ElectroCoMockException(HttpStatus.BAD_REQUEST, "INVALID_METER_NUMBER",
                    "Meter number must be exactly 8 digits");
        }
        Customer customer = customers.get(meterNumber);
        if (customer == null) {
            throw new ElectroCoMockException(HttpStatus.NOT_FOUND, "METER_NOT_FOUND",
                    "No customer found for meter number " + meterNumber);
        }
        return customer;
    }

    private void validate(PaymentRequest request) {
        if (request == null) {
            throw badRequest("INVALID_REQUEST_BODY", "Request body is required");
        }
        if (request.meterNumber() == null || !METER_FORMAT.matcher(request.meterNumber()).matches()) {
            throw badRequest("INVALID_METER_NUMBER", "Meter number must be exactly 8 digits");
        }
        if (request.reference() == null || request.reference().isBlank()
                || request.reference().length() > MAX_REFERENCE_LENGTH) {
            throw badRequest("INVALID_REFERENCE",
                    "Reference is required and must be at most " + MAX_REFERENCE_LENGTH + " characters");
        }
        if (request.amount() == null || request.amount().signum() <= 0
                || request.amount().stripTrailingZeros().scale() > 2) {
            throw badRequest("INVALID_AMOUNT",
                    "Amount must be greater than zero with at most 2 decimal places");
        }
    }

    private static ElectroCoMockException badRequest(String code, String message) {
        return new ElectroCoMockException(HttpStatus.BAD_REQUEST, code, message);
    }

    private static void sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
