package com.paylink.paylink.billers.topupnet.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.CallbackPayload;
import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.TopUpRequest;
import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.TopUpResponse;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Plain unit tests: no Spring context, no database, no real waiting, no real HTTP. */
class TopUpNetMockServiceTest {

    private static final String CALLBACK_URL = "http://localhost:8080/api/billers/topupnet/callback";

    private final List<Runnable> scheduledTasks = new ArrayList<>();
    private final List<Long> scheduledDelays = new ArrayList<>();
    private final List<CallbackPayload> sentCallbacks = new ArrayList<>();
    private final List<String> sentUrls = new ArrayList<>();
    private TopUpNetMockService service;

    @BeforeEach
    void setUp() {
        scheduledTasks.clear();
        scheduledDelays.clear();
        sentCallbacks.clear();
        sentUrls.clear();
        service = new TopUpNetMockService(5_000, (task, delay) -> {
            scheduledTasks.add(task);
            scheduledDelays.add(delay);
        }, (url, payload) -> {
            sentUrls.add(url);
            sentCallbacks.add(payload);
        });
    }

    private static TopUpRequest request(String phone, String amount, String reference) {
        return new TopUpRequest(phone, amount == null ? null : new BigDecimal(amount), reference, CALLBACK_URL);
    }

    private void runScheduled() {
        new ArrayList<>(scheduledTasks).forEach(Runnable::run);
    }

    private void assertError(Runnable call, HttpStatus status, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(TopUpNetMockException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(status);
                    assertThat(ex.getErrorCode()).isEqualTo(code);
                });
    }

    // ---- accept: success ----

    @Test
    void accept_valid_returnsAcceptedImmediatelyAndSendsNoCallbackYet() {
        TopUpResponse response = service.accept(request("01012345678", "50.00", "REF-1"));

        assertThat(response.status()).isEqualTo("ACCEPTED");
        assertThat(response.transactionId()).startsWith("TUN-");
        assertThat(response.reference()).isEqualTo("REF-1");
        assertThat(response.phoneNumber()).isEqualTo("01012345678");
        assertThat(response.amount()).isEqualByComparingTo("50.00");
        assertThat(response.currency()).isEqualTo("EGP");
        assertThat(response.operator()).isEqualTo("VODAFONE");
        assertThat(response.completedAt()).isNull();
        assertThat(scheduledDelays).containsExactly(5_000L);
        assertThat(sentCallbacks).as("the callback must come later, not inside accept()").isEmpty();
    }

    @Test
    void accept_detectsOperatorFromPrefix() {
        assertThat(service.accept(request("01112345678", "10", "O1")).operator()).isEqualTo("ETISALAT");
        assertThat(service.accept(request("01212345678", "10", "O2")).operator()).isEqualTo("ORANGE");
        assertThat(service.accept(request("01512345678", "10", "O3")).operator()).isEqualTo("WE");
    }

    @Test
    void callback_normalNumber_sendsSingleSuccessToCallbackUrl() {
        TopUpResponse accepted = service.accept(request("01012345678", "50.00", "REF-2"));

        runScheduled();

        assertThat(sentCallbacks).hasSize(1);
        assertThat(sentUrls).containsExactly(CALLBACK_URL);
        CallbackPayload callback = sentCallbacks.get(0);
        assertThat(callback.status()).isEqualTo("SUCCESS");
        assertThat(callback.transactionId()).isEqualTo(accepted.transactionId());
        assertThat(callback.reference()).isEqualTo("REF-2");
        assertThat(callback.amount()).isEqualByComparingTo("50.00");
        assertThat(callback.completedAt()).isNotNull();
        assertThat(service.getTopUp("REF-2").status()).isEqualTo("SUCCESS");
    }

    @Test
    void accept_sameReferenceAndDetails_returnsSameTransactionWithoutSecondCallback() {
        TopUpResponse first = service.accept(request("01012345678", "50.00", "REF-3"));
        TopUpResponse second = service.accept(request("01012345678", "50", "REF-3"));

        assertThat(second.transactionId()).isEqualTo(first.transactionId());
        assertThat(scheduledTasks).hasSize(1);
    }

    @Test
    void accept_sameReferenceDifferentAmount_isConflict() {
        service.accept(request("01012345678", "50.00", "REF-4"));

        assertError(() -> service.accept(request("01012345678", "10.00", "REF-4")),
                HttpStatus.CONFLICT, "REFERENCE_REUSED");
    }

    @Test
    void getTopUp_returnsRecordedTopUp_orNotFound() {
        TopUpResponse accepted = service.accept(request("01012345678", "50.00", "REF-5"));

        assertThat(service.getTopUp("REF-5").transactionId()).isEqualTo(accepted.transactionId());
        assertError(() -> service.getTopUp("NOPE"), HttpStatus.NOT_FOUND, "TOPUP_NOT_FOUND");
    }

    // ---- accept: invalid input ----

    @Test
    void accept_nullRequest_isBadRequest() {
        assertError(() -> service.accept(null), HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY");
    }

    @Test
    void accept_invalidPhone_isBadRequest() {
        for (String bad : new String[] {null, "", "0101234567", "010123456789", "01312345678", "02012345678", "abcdefghijk"}) {
            assertError(() -> service.accept(request(bad, "10.00", "R")), HttpStatus.BAD_REQUEST, "INVALID_PHONE_NUMBER");
        }
    }

    @Test
    void accept_invalidAmount_isBadRequest() {
        for (String bad : new String[] {null, "0", "-5.00", "10.005"}) {
            assertError(() -> service.accept(request("01012345678", bad, "R")), HttpStatus.BAD_REQUEST, "INVALID_AMOUNT");
        }
    }

    @Test
    void accept_invalidReference_isBadRequest() {
        assertError(() -> service.accept(request("01012345678", "10.00", null)), HttpStatus.BAD_REQUEST, "INVALID_REFERENCE");
        assertError(() -> service.accept(request("01012345678", "10.00", "  ")), HttpStatus.BAD_REQUEST, "INVALID_REFERENCE");
        assertError(() -> service.accept(request("01012345678", "10.00", "x".repeat(65))),
                HttpStatus.BAD_REQUEST, "INVALID_REFERENCE");
    }

    @Test
    void accept_invalidCallbackUrl_isBadRequest() {
        for (String bad : new String[] {null, "", "not a url", "ftp://host/x", "/relative/path"}) {
            TopUpRequest request = new TopUpRequest("01012345678", new BigDecimal("10.00"), "R", bad);
            assertError(() -> service.accept(request), HttpStatus.BAD_REQUEST, "INVALID_CALLBACK_URL");
        }
    }

    // ---- controlled scenarios ----

    @Test
    void scenario_serverErrorPhone_returns500_andRecordsNothing() {
        assertError(() -> service.accept(request(TopUpNetMockService.SERVER_ERROR_PHONE, "10.00", "S1")),
                HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");
        assertError(() -> service.getTopUp("S1"), HttpStatus.NOT_FOUND, "TOPUP_NOT_FOUND");
        assertThat(scheduledTasks).isEmpty();
    }

    @Test
    void scenario_refusedPhone_returns422() {
        assertError(() -> service.accept(request(TopUpNetMockService.REFUSED_PHONE, "10.00", "S2")),
                HttpStatus.UNPROCESSABLE_ENTITY, "TOPUP_REFUSED");
        assertThat(scheduledTasks).isEmpty();
    }

    @Test
    void scenario_callbackFailedPhone_sendsFailedCallback() {
        service.accept(request(TopUpNetMockService.CALLBACK_FAILED_PHONE, "10.00", "S3"));

        runScheduled();

        assertThat(sentCallbacks).hasSize(1);
        assertThat(sentCallbacks.get(0).status()).isEqualTo("FAILED");
        assertThat(service.getTopUp("S3").status()).isEqualTo("FAILED");
    }

    @Test
    void scenario_duplicateCallbackPhone_sendsSameSuccessTwice() {
        service.accept(request(TopUpNetMockService.DUPLICATE_CALLBACK_PHONE, "10.00", "S4"));

        runScheduled();

        assertThat(sentCallbacks).hasSize(2);
        assertThat(sentCallbacks.get(0)).isEqualTo(sentCallbacks.get(1));
        assertThat(sentCallbacks.get(0).status()).isEqualTo("SUCCESS");
    }

    @Test
    void scenario_noCallbackPhone_staysAcceptedAndNeverCallsBack() {
        service.accept(request(TopUpNetMockService.NO_CALLBACK_PHONE, "10.00", "S5"));

        runScheduled();

        assertThat(scheduledTasks).isEmpty();
        assertThat(sentCallbacks).isEmpty();
        assertThat(service.getTopUp("S5").status()).isEqualTo("ACCEPTED");
    }

    // ---- manual trigger ----

    @Test
    void trigger_deliversNowAndTheLaterScheduledRunDoesNotSendAgain() {
        service.accept(request("01012345678", "50.00", "T1"));

        TopUpResponse triggered = service.triggerCallback("T1");
        runScheduled();

        assertThat(triggered.status()).isEqualTo("SUCCESS");
        assertThat(sentCallbacks).hasSize(1);
    }

    @Test
    void trigger_calledTwice_resendsTheSameFinalResult() {
        service.accept(request("01012345678", "50.00", "T2"));

        service.triggerCallback("T2");
        service.triggerCallback("T2");

        assertThat(sentCallbacks).hasSize(2);
        assertThat(sentCallbacks.get(0)).isEqualTo(sentCallbacks.get(1));
    }

    @Test
    void trigger_noCallbackPhone_canStillBeForcedManually() {
        service.accept(request(TopUpNetMockService.NO_CALLBACK_PHONE, "10.00", "T3"));

        service.triggerCallback("T3");

        assertThat(sentCallbacks).hasSize(1);
        assertThat(sentCallbacks.get(0).status()).isEqualTo("SUCCESS");
    }

    @Test
    void trigger_unknownReference_isNotFound() {
        assertError(() -> service.triggerCallback("NOPE"), HttpStatus.NOT_FOUND, "TOPUP_NOT_FOUND");
    }

    @Test
    void callbackSenderFailure_doesNotCrashTheMock() {
        TopUpNetMockService failing = new TopUpNetMockService(0, (task, delay) -> scheduledTasks.add(task),
                (url, payload) -> {
                    throw new IllegalStateException("receiver is down");
                });
        failing.accept(request("01012345678", "10.00", "F1"));

        runScheduled(); // must not throw

        assertThat(failing.getTopUp("F1").status()).isEqualTo("SUCCESS");
    }
}
