package com.paylink.paylink.billers.topupnet.callback;

import com.paylink.paylink.billers.topupnet.callback.TopUpNetCallbackDtos.CallbackRequest;
import com.paylink.paylink.billers.topupnet.callback.TopUpNetCallbackDtos.CallbackResponse;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Receives TopUpNet callbacks and makes them idempotent.
 *
 * A top-up is registered as PENDING when it is sent to TopUpNet. The first valid callback moves it to
 * SUCCESS or FAILED and notifies the listeners once. Any later callback with the same status is
 * ignored and logged; a later callback with a different status is rejected (409).
 *
 * State is kept in memory; the Payment Processing module owns the persisted payment status
 * and plugs in through {@link TopUpNetResultListener}.
 */
@Service
public class TopUpNetCallbackService {

    private static final Logger log = LoggerFactory.getLogger(TopUpNetCallbackService.class);

    public static final String RESULT_PROCESSED = "PROCESSED";
    public static final String RESULT_DUPLICATE_IGNORED = "DUPLICATE_IGNORED";

    private static final String PENDING = "PENDING";

    private static final class Tracked {
        private final String transactionId;
        private final BigDecimal amount;
        private String status = PENDING;

        Tracked(String transactionId, BigDecimal amount) {
            this.transactionId = transactionId;
            this.amount = amount;
        }
    }

    private final Map<String, Tracked> byReference = new ConcurrentHashMap<>();
    private final List<TopUpNetResultListener> listeners;

    @Autowired
    public TopUpNetCallbackService(ObjectProvider<TopUpNetResultListener> listeners) {
        this(listeners.orderedStream().toList());
    }

    TopUpNetCallbackService(List<TopUpNetResultListener> listeners) {
        this.listeners = List.copyOf(listeners);
    }

    /** Called by the integration when TopUpNet has ACCEPTED a top-up and a callback is now expected. */
    public void registerPending(String reference, String transactionId, BigDecimal amount) {
        byReference.putIfAbsent(reference, new Tracked(transactionId, amount));
    }

    public CallbackResponse handleCallback(CallbackRequest request) {
        validate(request);

        Tracked tracked = byReference.get(request.reference());
        if (tracked == null) {
            log.warn("TopUpNet callback for unknown reference {}", request.reference());
            throw new TopUpNetCallbackException(HttpStatus.NOT_FOUND, "UNKNOWN_TRANSACTION",
                    "No top-up found for reference " + request.reference());
        }
        if (!tracked.transactionId.equals(request.transactionId())
                || tracked.amount.compareTo(request.amount()) != 0) {
            log.warn("TopUpNet callback for {} does not match the registered top-up", request.reference());
            throw new TopUpNetCallbackException(HttpStatus.BAD_REQUEST, "CALLBACK_MISMATCH",
                    "transactionId or amount does not match the top-up registered for this reference");
        }

        synchronized (tracked) {
            if (!PENDING.equals(tracked.status)) {
                if (tracked.status.equals(request.status())) {
                    log.info("Duplicate TopUpNet callback ignored: reference={}, status={}",
                            request.reference(), request.status());
                    return new CallbackResponse(RESULT_DUPLICATE_IGNORED, request.reference(), tracked.status);
                }
                log.warn("Conflicting TopUpNet callback ignored: reference={}, already {}, received {}",
                        request.reference(), tracked.status, request.status());
                throw new TopUpNetCallbackException(HttpStatus.CONFLICT, "CONFLICTING_CALLBACK",
                        "Top-up " + request.reference() + " is already " + tracked.status);
            }

            tracked.status = request.status();
            try {
                for (TopUpNetResultListener listener : listeners) {
                    listener.onFinalResult(request.reference(), request.transactionId(), request.status());
                }
            } catch (RuntimeException e) {
                tracked.status = PENDING; // let TopUpNet's retry of this callback be processed again
                log.error("Processing TopUpNet callback for {} failed", request.reference(), e);
                throw new TopUpNetCallbackException(HttpStatus.INTERNAL_SERVER_ERROR, "PROCESSING_ERROR",
                        "The callback could not be processed; please retry");
            }
            return new CallbackResponse(RESULT_PROCESSED, request.reference(), tracked.status);
        }
    }

    private void validate(CallbackRequest request) {
        if (request == null) {
            throw badRequest("INVALID_REQUEST_BODY", "Request body is required");
        }
        if (isBlank(request.transactionId())) {
            throw badRequest("INVALID_CALLBACK_DATA", "transactionId is required");
        }
        if (isBlank(request.reference())) {
            throw badRequest("INVALID_CALLBACK_DATA", "reference is required");
        }
        if (!"SUCCESS".equals(request.status()) && !"FAILED".equals(request.status())) {
            throw badRequest("INVALID_STATUS", "status must be SUCCESS or FAILED");
        }
        if (request.amount() == null || request.amount().signum() <= 0) {
            throw badRequest("INVALID_CALLBACK_DATA", "amount is required and must be greater than zero");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static TopUpNetCallbackException badRequest(String code, String message) {
        return new TopUpNetCallbackException(HttpStatus.BAD_REQUEST, code, message);
    }
}
