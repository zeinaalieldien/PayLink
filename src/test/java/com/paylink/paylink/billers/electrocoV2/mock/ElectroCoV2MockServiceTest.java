package com.paylink.paylink.billers.electrocoV2.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.billers.electroco.mock.ElectroCoMockService;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2BillResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Exception;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Signer;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Plain unit tests of the v2 mock (signature check + v2/v1 translation) over the real v1 mock logic. */
class ElectroCoV2MockServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");
    private static final String TS = String.valueOf(NOW.getEpochSecond());

    private final ElectroCoV2Signer signer = new ElectroCoV2Signer("test-secret");
    private ElectroCoV2MockService service;

    @BeforeEach
    void setUp() {
        service = new ElectroCoV2MockService(new ElectroCoMockService(0), signer, 300,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private V2PaymentResponse pay(String meter, long piasters, String ref) {
        V2PaymentRequest request = new V2PaymentRequest(meter, piasters, ref);
        String signature = signer.sign("POST", "/payments", TS, ElectroCoV2Signer.paymentPayload(request));
        return service.pay(request, TS, signature);
    }

    private void assertError(Runnable call, HttpStatus status, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ElectroCoV2Exception.class, ex -> {
            assertThat(ex.getStatus()).isEqualTo(status);
            assertThat(ex.getErrorCode()).isEqualTo(code);
        });
    }

    // ---- v2 field names and piasters ----

    @Test
    void inquiry_returnsV2FieldsWithPiasters() {
        V2BillResponse bill = service.inquireBill("10000001", TS, signer.sign("GET", "/bills/10000001", TS, ""));

        assertThat(bill.meterId()).isEqualTo("10000001");
        assertThat(bill.subscriberName()).isEqualTo("Ahmed Hassan");
        assertThat(bill.amountDuePiasters()).isEqualTo(35_000L);
        assertThat(bill.currencyCode()).isEqualTo("EGP");
        assertThat(bill.period()).isEqualTo("2026-11");
        assertThat(bill.dueOn()).isEqualTo("2026-12-31");
    }

    @Test
    void payment_returnsV2FieldsWithPiasters() {
        V2PaymentResponse response = pay("10000001", 35_000L, "REF-1");

        assertThat(response.outcome()).isEqualTo("PAID");
        assertThat(response.electroTxnId()).startsWith("ELC-");
        assertThat(response.merchantRef()).isEqualTo("REF-1");
        assertThat(response.meterId()).isEqualTo("10000001");
        assertThat(response.amountPiasters()).isEqualTo(35_000L);
        assertThat(response.currencyCode()).isEqualTo("EGP");
    }

    @Test
    void payment_isIdempotentByReference_andReuseWithOtherAmountConflicts() {
        V2PaymentResponse first = pay("10000001", 35_000L, "REF-2");
        V2PaymentResponse second = pay("10000001", 35_000L, "REF-2");

        assertThat(second.electroTxnId()).isEqualTo(first.electroTxnId());
        assertError(() -> pay("10000001", 1_000L, "REF-2"), HttpStatus.CONFLICT, "REFERENCE_REUSED");
    }

    @Test
    void getPayment_returnsRecordedPayment_orNotFound() {
        V2PaymentResponse paid = pay("10000002", 10_000L, "REF-3");

        assertThat(service.getPayment("REF-3", TS, signer.sign("GET", "/payments/REF-3", TS, "")).electroTxnId())
                .isEqualTo(paid.electroTxnId());
        assertError(() -> service.getPayment("NOPE", TS, signer.sign("GET", "/payments/NOPE", TS, "")),
                HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND");
    }

    // ---- signature enforcement ----

    @Test
    void missingSignatureHeaders_are401() {
        V2PaymentRequest request = new V2PaymentRequest("10000001", 100L, "R");
        assertError(() -> service.pay(request, null, null), HttpStatus.UNAUTHORIZED, "MISSING_SIGNATURE");
        assertError(() -> service.pay(request, TS, null), HttpStatus.UNAUTHORIZED, "MISSING_SIGNATURE");
        assertError(() -> service.pay(request, null, "abc"), HttpStatus.UNAUTHORIZED, "MISSING_SIGNATURE");
        assertError(() -> service.inquireBill("10000001", "", ""), HttpStatus.UNAUTHORIZED, "MISSING_SIGNATURE");
    }

    @Test
    void wrongSignature_is401() {
        V2PaymentRequest request = new V2PaymentRequest("10000001", 100L, "R");
        assertError(() -> service.pay(request, TS, "deadbeef"), HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE");
        String otherSecret = new ElectroCoV2Signer("other").sign("POST", "/payments", TS,
                ElectroCoV2Signer.paymentPayload(request));
        assertError(() -> service.pay(request, TS, otherSecret), HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE");
    }

    @Test
    void tamperedAmount_isDetected() {
        V2PaymentRequest signed = new V2PaymentRequest("10000001", 100L, "R");
        String signature = signer.sign("POST", "/payments", TS, ElectroCoV2Signer.paymentPayload(signed));

        assertError(() -> service.pay(new V2PaymentRequest("10000001", 999_999L, "R"), TS, signature),
                HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE");
    }

    @Test
    void signatureForAnotherPath_isRejected() {
        String billSignature = signer.sign("GET", "/bills/10000001", TS, "");

        assertError(() -> service.inquireBill("10000002", TS, billSignature), HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE");
    }

    @Test
    void staleOrInvalidTimestamp_is401_evenWithMatchingSignature() {
        String old = String.valueOf(NOW.getEpochSecond() - 301);
        assertError(() -> service.inquireBill("10000001", old, signer.sign("GET", "/bills/10000001", old, "")),
                HttpStatus.UNAUTHORIZED, "STALE_TIMESTAMP");
        String future = String.valueOf(NOW.getEpochSecond() + 301);
        assertError(() -> service.inquireBill("10000001", future, signer.sign("GET", "/bills/10000001", future, "")),
                HttpStatus.UNAUTHORIZED, "STALE_TIMESTAMP");
        assertError(() -> service.inquireBill("10000001", "yesterday", "sig"), HttpStatus.UNAUTHORIZED, "INVALID_TIMESTAMP");

        String edge = String.valueOf(NOW.getEpochSecond() - 300);
        assertThat(service.inquireBill("10000001", edge, signer.sign("GET", "/bills/10000001", edge, "")).meterId())
                .isEqualTo("10000001");
    }

    // ---- v1 behaviour preserved, errors relabelled ----

    @Test
    void v1Errors_comeBackAsV2Errors() {
        assertError(() -> service.inquireBill("12345678", TS, signer.sign("GET", "/bills/12345678", TS, "")),
                HttpStatus.NOT_FOUND, "METER_NOT_FOUND");
        assertError(() -> service.inquireBill("abc", TS, signer.sign("GET", "/bills/abc", TS, "")),
                HttpStatus.BAD_REQUEST, "INVALID_METER_NUMBER");
        assertError(() -> pay("10000001", 0L, "R"), HttpStatus.BAD_REQUEST, "INVALID_AMOUNT");
        assertError(() -> pay("10000001", -5L, "R"), HttpStatus.BAD_REQUEST, "INVALID_AMOUNT");
        assertError(() -> pay("10000001", 100L, " "), HttpStatus.BAD_REQUEST, "INVALID_REFERENCE");
    }

    @Test
    void missingPiasterAmount_isInvalidAmount() {
        V2PaymentRequest request = new V2PaymentRequest("10000001", null, "R");
        String signature = signer.sign("POST", "/payments", TS, ElectroCoV2Signer.paymentPayload(request));

        assertError(() -> service.pay(request, TS, signature), HttpStatus.BAD_REQUEST, "INVALID_AMOUNT");
    }

    @Test
    void nullBody_isInvalidRequestBody_afterSignatureCheck() {
        String signature = signer.sign("POST", "/payments", TS, "");

        assertError(() -> service.pay(null, TS, signature), HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY");
    }

    @Test
    void scenarioMeters_behaveAsInV1() {
        assertError(() -> pay(ElectroCoMockService.SERVER_ERROR_METER, 1_000L, "S1"),
                HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");
        assertError(() -> pay(ElectroCoMockService.REFUSED_METER, 1_000L, "S2"),
                HttpStatus.UNPROCESSABLE_ENTITY, "PAYMENT_REFUSED");

        V2PaymentResponse slow = pay(ElectroCoMockService.SLOW_RESPONSE_METER, 1_000L, "S3");
        assertThat(slow.outcome()).isEqualTo("PAID");
    }
}
