package com.paylink.paylink.billers.topupnet.callback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.billers.topupnet.callback.TopUpNetCallbackDtos.CallbackRequest;
import com.paylink.paylink.billers.topupnet.callback.TopUpNetCallbackDtos.CallbackResponse;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Plain unit tests: no Spring context, no database. */
class TopUpNetCallbackServiceTest {

    private final List<String> notifications = new ArrayList<>();
    private TopUpNetCallbackService service;

    @BeforeEach
    void setUp() {
        notifications.clear();
        service = new TopUpNetCallbackService(List.of(
                (reference, transactionId, status) -> notifications.add(reference + ":" + status)));
        service.registerPending("REF-1", "TUN-1", new BigDecimal("50.00"));
    }

    private static CallbackRequest callback(String transactionId, String reference, String status, String amount) {
        return new CallbackRequest(transactionId, reference, status, "01012345678",
                amount == null ? null : new BigDecimal(amount), "EGP", "2026-12-15T10:00:00Z");
    }

    private void assertError(Runnable call, HttpStatus status, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(TopUpNetCallbackException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(status);
                    assertThat(ex.getErrorCode()).isEqualTo(code);
                });
    }

    @Test
    void successCallback_isProcessedAndListenerNotifiedOnce() {
        CallbackResponse response = service.handleCallback(callback("TUN-1", "REF-1", "SUCCESS", "50.00"));

        assertThat(response.result()).isEqualTo("PROCESSED");
        assertThat(response.status()).isEqualTo("SUCCESS");
        assertThat(notifications).containsExactly("REF-1:SUCCESS");
    }

    @Test
    void failedCallback_isProcessed() {
        CallbackResponse response = service.handleCallback(callback("TUN-1", "REF-1", "FAILED", "50.00"));

        assertThat(response.result()).isEqualTo("PROCESSED");
        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(notifications).containsExactly("REF-1:FAILED");
    }

    @Test
    void duplicateCallback_isIgnored_andListenerNotNotifiedTwice() {
        service.handleCallback(callback("TUN-1", "REF-1", "SUCCESS", "50.00"));
        CallbackResponse second = service.handleCallback(callback("TUN-1", "REF-1", "SUCCESS", "50.00"));

        assertThat(second.result()).isEqualTo("DUPLICATE_IGNORED");
        assertThat(second.status()).isEqualTo("SUCCESS");
        assertThat(notifications).hasSize(1);
    }

    @Test
    void conflictingCallbackAfterFinalResult_isRejectedAndChangesNothing() {
        service.handleCallback(callback("TUN-1", "REF-1", "SUCCESS", "50.00"));

        assertError(() -> service.handleCallback(callback("TUN-1", "REF-1", "FAILED", "50.00")),
                HttpStatus.CONFLICT, "CONFLICTING_CALLBACK");
        assertThat(notifications).containsExactly("REF-1:SUCCESS");
    }

    @Test
    void unknownTransaction_isNotFound() {
        assertError(() -> service.handleCallback(callback("TUN-9", "NOPE", "SUCCESS", "50.00")),
                HttpStatus.NOT_FOUND, "UNKNOWN_TRANSACTION");
        assertThat(notifications).isEmpty();
    }

    @Test
    void mismatchedTransactionIdOrAmount_isRejectedAndNotProcessed() {
        assertError(() -> service.handleCallback(callback("TUN-OTHER", "REF-1", "SUCCESS", "50.00")),
                HttpStatus.BAD_REQUEST, "CALLBACK_MISMATCH");
        assertError(() -> service.handleCallback(callback("TUN-1", "REF-1", "SUCCESS", "49.00")),
                HttpStatus.BAD_REQUEST, "CALLBACK_MISMATCH");
        assertThat(notifications).isEmpty();
    }

    @Test
    void invalidCallbackData_isBadRequest() {
        assertError(() -> service.handleCallback(null), HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY");
        assertError(() -> service.handleCallback(callback(null, "REF-1", "SUCCESS", "50.00")),
                HttpStatus.BAD_REQUEST, "INVALID_CALLBACK_DATA");
        assertError(() -> service.handleCallback(callback("TUN-1", " ", "SUCCESS", "50.00")),
                HttpStatus.BAD_REQUEST, "INVALID_CALLBACK_DATA");
        assertError(() -> service.handleCallback(callback("TUN-1", "REF-1", "SUCCESS", null)),
                HttpStatus.BAD_REQUEST, "INVALID_CALLBACK_DATA");
        assertError(() -> service.handleCallback(callback("TUN-1", "REF-1", "SUCCESS", "0")),
                HttpStatus.BAD_REQUEST, "INVALID_CALLBACK_DATA");
        for (String badStatus : new String[] {null, "", "PENDING", "success", "ACCEPTED"}) {
            assertError(() -> service.handleCallback(callback("TUN-1", "REF-1", badStatus, "50.00")),
                    HttpStatus.BAD_REQUEST, "INVALID_STATUS");
        }
        assertThat(notifications).isEmpty();
    }

    @Test
    void listenerFailure_returns500_andTheRetryIsProcessedAgain() {
        AtomicInteger calls = new AtomicInteger();
        TopUpNetCallbackService flaky = new TopUpNetCallbackService(List.of((reference, transactionId, status) -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("database down");
            }
        }));
        flaky.registerPending("REF-2", "TUN-2", new BigDecimal("10.00"));

        assertError(() -> flaky.handleCallback(callback("TUN-2", "REF-2", "SUCCESS", "10.00")),
                HttpStatus.INTERNAL_SERVER_ERROR, "PROCESSING_ERROR");
        CallbackResponse retry = flaky.handleCallback(callback("TUN-2", "REF-2", "SUCCESS", "10.00"));

        assertThat(retry.result()).isEqualTo("PROCESSED");
        assertThat(calls).hasValue(2);
    }

    @Test
    void noListeners_callbackStillProcessed() {
        TopUpNetCallbackService bare = new TopUpNetCallbackService(List.of());
        bare.registerPending("REF-3", "TUN-3", new BigDecimal("10.00"));

        assertThat(bare.handleCallback(callback("TUN-3", "REF-3", "SUCCESS", "10.00")).result())
                .isEqualTo("PROCESSED");
    }

    @Test
    void concurrentDuplicateCallbacks_areProcessedExactlyOnce() throws Exception {
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return service.handleCallback(callback("TUN-1", "REF-1", "SUCCESS", "50.00")).result();
            }));
        }
        start.countDown();
        int processed = 0;
        for (Future<String> result : results) {
            if ("PROCESSED".equals(result.get(5, TimeUnit.SECONDS))) {
                processed++;
            }
        }
        pool.shutdownNow();

        assertThat(processed).isEqualTo(1);
        assertThat(notifications).hasSize(1);
    }
}
