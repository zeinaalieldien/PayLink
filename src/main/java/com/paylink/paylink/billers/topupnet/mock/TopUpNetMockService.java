package com.paylink.paylink.billers.topupnet.mock;

import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.CallbackPayload;
import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.TopUpRequest;
import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.TopUpResponse;
import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Business logic of the TopUpNet mock. No real provider, no database: data lives in memory.
 *
 * TopUpNet is ASYNCHRONOUS: POST /topups answers "ACCEPTED" at once, then (after a configurable
 * delay; "minutes" in real life) the mock POSTs the final result to the caller's callbackUrl.
 *
 * Special "scenario" phone numbers (01099999901-01099999905) trigger controlled behaviour so every
 * hard case can be tested. Normal numbers always end in a single SUCCESS callback.
 */
@Service
@ConditionalOnProperty(prefix = "paylink.mock.topupnet", name = "enabled", havingValue = "true", matchIfMissing = true)
public class TopUpNetMockService {

    private static final Logger log = LoggerFactory.getLogger(TopUpNetMockService.class);

    public static final String CURRENCY = "EGP";

    public static final String STATUS_ACCEPTED = "ACCEPTED";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_FAILED = "FAILED";

    /** Accepting the top-up fails with HTTP 500. Nothing is recorded. */
    public static final String SERVER_ERROR_PHONE = "01099999901";
    /** Accepting the top-up is refused with HTTP 422. Nothing is recorded. */
    public static final String REFUSED_PHONE = "01099999902";
    /** Accepted, then the callback reports FAILED. */
    public static final String CALLBACK_FAILED_PHONE = "01099999903";
    /** Accepted, then the callback reports SUCCESS TWICE (hard case 6). */
    public static final String DUPLICATE_CALLBACK_PHONE = "01099999904";
    /** Accepted, but TopUpNet never calls back (stays ACCEPTED; PayLink must re-query / reconcile). */
    public static final String NO_CALLBACK_PHONE = "01099999905";

    private static final Pattern PHONE_FORMAT = Pattern.compile("01[0125]\\d{8}");
    private static final int MAX_REFERENCE_LENGTH = 64;

    /** Schedules a task to run after a delay. Replaced by a fake in tests. */
    @FunctionalInterface
    interface Scheduler {
        void schedule(Runnable task, long delayMs);
    }

    /** Delivers a callback to the caller's URL. Replaced by a recorder in tests. */
    @FunctionalInterface
    interface CallbackSender {
        void send(String callbackUrl, CallbackPayload payload);
    }

    /** One accepted top-up. Mutable only through synchronized methods. */
    private static final class TopUp {
        private final String transactionId;
        private final String reference;
        private final String phoneNumber;
        private final BigDecimal amount;
        private final String callbackUrl;
        private final String acceptedAt;
        private String status = STATUS_ACCEPTED;
        private String completedAt;
        private int deliveries;

        TopUp(String transactionId, TopUpRequest request) {
            this.transactionId = transactionId;
            this.reference = request.reference();
            this.phoneNumber = request.phoneNumber();
            this.amount = request.amount();
            this.callbackUrl = request.callbackUrl();
            this.acceptedAt = Instant.now().toString();
        }

        synchronized TopUpResponse toResponse() {
            return new TopUpResponse(status, transactionId, reference, phoneNumber, amount, CURRENCY,
                    operatorOf(phoneNumber), acceptedAt, completedAt);
        }

        synchronized boolean sameRequest(TopUpRequest other) {
            return phoneNumber.equals(other.phoneNumber()) && amount.compareTo(other.amount()) == 0;
        }
    }

    private final Map<String, TopUp> topUpsByReference = new ConcurrentHashMap<>();
    private final long callbackDelayMs;
    private final Scheduler scheduler;
    private final CallbackSender sender;
    private final ScheduledExecutorService executor;

    @Autowired
    public TopUpNetMockService(
            @Value("${paylink.mock.topupnet.callback-delay-ms:5000}") long callbackDelayMs) {
        this(callbackDelayMs, null, null);
    }

    /** Used by tests so no real waiting and no real HTTP call is needed. */
    TopUpNetMockService(long callbackDelayMs, Scheduler scheduler, CallbackSender sender) {
        this.callbackDelayMs = callbackDelayMs;
        if (scheduler == null) {
            this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "topupnet-mock-callbacks");
                thread.setDaemon(true);
                return thread;
            });
            this.scheduler = (task, delayMs) -> executor.schedule(task, delayMs, TimeUnit.MILLISECONDS);
        } else {
            this.executor = null;
            this.scheduler = scheduler;
        }
        this.sender = sender != null ? sender : TopUpNetMockService::sendOverHttp;
    }

    @PreDestroy
    void shutdown() {
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    /** POST /topups: validate, record, answer ACCEPTED, and schedule the callback. */
    public TopUpResponse accept(TopUpRequest request) {
        validate(request);

        TopUp existing = topUpsByReference.get(request.reference());
        if (existing != null) {
            return replayOrConflict(existing, request);
        }

        switch (request.phoneNumber()) {
            case SERVER_ERROR_PHONE -> throw new TopUpNetMockException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "INTERNAL_ERROR", "TopUpNet is temporarily unable to accept top-ups");
            case REFUSED_PHONE -> throw new TopUpNetMockException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "TOPUP_REFUSED", "TopUpNet refused the top-up for this phone number");
            default -> {
                // accepted
            }
        }

        TopUp topUp = new TopUp("TUN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), request);
        TopUp raced = topUpsByReference.putIfAbsent(request.reference(), topUp);
        if (raced != null) {
            return replayOrConflict(raced, request);
        }

        if (!NO_CALLBACK_PHONE.equals(request.phoneNumber())) {
            scheduler.schedule(() -> deliverScheduledCallback(topUp), callbackDelayMs);
        }
        return topUp.toResponse();
    }

    /** GET /topups/{reference}: lets PayLink re-query a top-up that never called back. */
    public TopUpResponse getTopUp(String reference) {
        return find(reference).toResponse();
    }

    /**
     * Mock-only: deliver the callback now. If the top-up is still ACCEPTED it is decided first;
     * if it is already decided the same final result is sent again (a duplicate callback).
     */
    public TopUpResponse triggerCallback(String reference) {
        TopUp topUp = find(reference);
        deliver(topUp);
        return topUp.toResponse();
    }

    private void deliverScheduledCallback(TopUp topUp) {
        synchronized (topUp) {
            if (topUp.deliveries > 0) {
                return; // already delivered by a manual trigger
            }
        }
        deliver(topUp);
        if (DUPLICATE_CALLBACK_PHONE.equals(topUp.phoneNumber)) {
            deliver(topUp);
        }
    }

    private void deliver(TopUp topUp) {
        CallbackPayload payload;
        synchronized (topUp) {
            if (STATUS_ACCEPTED.equals(topUp.status)) {
                topUp.status = CALLBACK_FAILED_PHONE.equals(topUp.phoneNumber) ? STATUS_FAILED : STATUS_SUCCESS;
                topUp.completedAt = Instant.now().toString();
            }
            topUp.deliveries++;
            payload = new CallbackPayload(topUp.transactionId, topUp.reference, topUp.status,
                    topUp.phoneNumber, topUp.amount, CURRENCY, topUp.completedAt);
        }
        try {
            sender.send(topUp.callbackUrl, payload);
        } catch (RuntimeException e) {
            // A broken receiver must never crash the mock.
            log.warn("TopUpNet mock could not deliver callback for {} to {}: {}",
                    topUp.reference, topUp.callbackUrl, e.getMessage());
        }
    }

    private TopUp find(String reference) {
        TopUp topUp = reference == null ? null : topUpsByReference.get(reference);
        if (topUp == null) {
            throw new TopUpNetMockException(HttpStatus.NOT_FOUND, "TOPUP_NOT_FOUND",
                    "No top-up found for reference " + reference);
        }
        return topUp;
    }

    private TopUpResponse replayOrConflict(TopUp existing, TopUpRequest request) {
        if (!existing.sameRequest(request)) {
            throw new TopUpNetMockException(HttpStatus.CONFLICT, "REFERENCE_REUSED",
                    "Reference " + request.reference() + " was already used with different details");
        }
        return existing.toResponse();
    }

    private void validate(TopUpRequest request) {
        if (request == null) {
            throw badRequest("INVALID_REQUEST_BODY", "Request body is required");
        }
        if (request.phoneNumber() == null || !PHONE_FORMAT.matcher(request.phoneNumber()).matches()) {
            throw badRequest("INVALID_PHONE_NUMBER",
                    "Phone number must be an Egyptian mobile number: 11 digits starting with 010, 011, 012 or 015");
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
        if (!isHttpUrl(request.callbackUrl())) {
            throw badRequest("INVALID_CALLBACK_URL", "callbackUrl is required and must be an http(s) URL");
        }
    }

    private static boolean isHttpUrl(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static String operatorOf(String phoneNumber) {
        return switch (phoneNumber.substring(0, 3)) {
            case "010" -> "VODAFONE";
            case "011" -> "ETISALAT";
            case "012" -> "ORANGE";
            default -> "WE";
        };
    }

    private static TopUpNetMockException badRequest(String code, String message) {
        return new TopUpNetMockException(HttpStatus.BAD_REQUEST, code, message);
    }

    private static void sendOverHttp(String callbackUrl, CallbackPayload payload) {
        RestClient.create().post()
                .uri(callbackUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .toBodilessEntity();
    }
}
