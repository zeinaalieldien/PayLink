package com.paylink.paylink.billers.electroco.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.BillInquiryResponse;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentRequest;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentResponse;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Plain unit tests: no Spring context, no database, no real waiting. */
class ElectroCoMockServiceTest {

    private final List<Long> sleeps = new ArrayList<>();
    private ElectroCoMockService service;

    @BeforeEach
    void setUp() {
        sleeps.clear();
        service = new ElectroCoMockService(12_000, sleeps::add);
    }

    private static PaymentRequest request(String meter, String amount, String reference) {
        return new PaymentRequest(meter, amount == null ? null : new BigDecimal(amount), reference);
    }

    private void assertError(Runnable call, HttpStatus status, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(ElectroCoMockException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(status);
                    assertThat(ex.getErrorCode()).isEqualTo(code);
                });
    }

    // ---- inquiry ----

    @Test
    void inquiry_validMeter_returnsBill() {
        BillInquiryResponse bill = service.inquireBill("10000001");

        assertThat(bill.meterNumber()).isEqualTo("10000001");
        assertThat(bill.customerName()).isEqualTo("Ahmed Hassan");
        assertThat(bill.amountDue()).isEqualByComparingTo("350.00");
        assertThat(bill.currency()).isEqualTo("EGP");
    }

    @Test
    void inquiry_unknownMeter_isNotFound() {
        assertError(() -> service.inquireBill("12345678"), HttpStatus.NOT_FOUND, "METER_NOT_FOUND");
    }

    @Test
    void inquiry_malformedMeter_isBadRequest() {
        assertError(() -> service.inquireBill("abc"), HttpStatus.BAD_REQUEST, "INVALID_METER_NUMBER");
    }

    // ---- payment: success ----

    @Test
    void payment_valid_returnsPaidImmediatelyWithoutDelay() {
        PaymentResponse response = service.pay(request("10000001", "350.00", "REF-1"));

        assertThat(response.status()).isEqualTo("PAID");
        assertThat(response.transactionId()).startsWith("ELC-");
        assertThat(response.reference()).isEqualTo("REF-1");
        assertThat(response.amount()).isEqualByComparingTo("350.00");
        assertThat(response.currency()).isEqualTo("EGP");
        assertThat(sleeps).as("normal payments must never be delayed").isEmpty();
    }

    @Test
    void payment_sameReferenceAndDetails_returnsSameResult() {
        PaymentResponse first = service.pay(request("10000001", "350.00", "REF-2"));
        PaymentResponse second = service.pay(request("10000001", "350", "REF-2"));

        assertThat(second.transactionId()).isEqualTo(first.transactionId());
    }

    @Test
    void payment_sameReferenceDifferentAmount_isConflict() {
        service.pay(request("10000001", "350.00", "REF-3"));

        assertError(() -> service.pay(request("10000001", "10.00", "REF-3")),
                HttpStatus.CONFLICT, "REFERENCE_REUSED");
    }

    @Test
    void payment_canBeQueriedByReference() {
        PaymentResponse paid = service.pay(request("10000002", "100.00", "REF-4"));

        assertThat(service.getPayment("REF-4").transactionId()).isEqualTo(paid.transactionId());
        assertError(() -> service.getPayment("NOPE"), HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND");
    }

    // ---- payment: invalid input ----

    @Test
    void payment_nullRequest_isBadRequest() {
        assertError(() -> service.pay(null), HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY");
    }

    @Test
    void payment_invalidMeter_isBadRequest() {
        assertError(() -> service.pay(request("12", "10.00", "R")), HttpStatus.BAD_REQUEST, "INVALID_METER_NUMBER");
        assertError(() -> service.pay(request(null, "10.00", "R")), HttpStatus.BAD_REQUEST, "INVALID_METER_NUMBER");
    }

    @Test
    void payment_invalidAmount_isBadRequest() {
        for (String bad : new String[] {null, "0", "-5.00", "10.005"}) {
            assertError(() -> service.pay(request("10000001", bad, "R")), HttpStatus.BAD_REQUEST, "INVALID_AMOUNT");
        }
    }

    @Test
    void payment_invalidReference_isBadRequest() {
        assertError(() -> service.pay(request("10000001", "10.00", null)), HttpStatus.BAD_REQUEST, "INVALID_REFERENCE");
        assertError(() -> service.pay(request("10000001", "10.00", "  ")), HttpStatus.BAD_REQUEST, "INVALID_REFERENCE");
        assertError(() -> service.pay(request("10000001", "10.00", "x".repeat(65))),
                HttpStatus.BAD_REQUEST, "INVALID_REFERENCE");
    }

    @Test
    void payment_unknownMeter_isNotFound() {
        assertError(() -> service.pay(request("12345678", "10.00", "R")), HttpStatus.NOT_FOUND, "METER_NOT_FOUND");
    }

    // ---- controlled failure scenarios ----

    @Test
    void scenario_serverErrorMeter_returns500_andRecordsNothing() {
        assertError(() -> service.pay(request(ElectroCoMockService.SERVER_ERROR_METER, "10.00", "S1")),
                HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");
        assertError(() -> service.getPayment("S1"), HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND");
    }

    @Test
    void scenario_refusedMeter_returns422() {
        assertError(() -> service.pay(request(ElectroCoMockService.REFUSED_METER, "10.00", "S2")),
                HttpStatus.UNPROCESSABLE_ENTITY, "PAYMENT_REFUSED");
    }

    @Test
    void scenario_slowMeter_waitsConfiguredDelay_thenPaysAndIsRecorded() {
        PaymentResponse response = service.pay(request(ElectroCoMockService.SLOW_RESPONSE_METER, "10.00", "S3"));

        assertThat(sleeps).containsExactly(12_000L);
        assertThat(response.status()).isEqualTo("PAID");
        assertThat(service.getPayment("S3").transactionId()).isEqualTo(response.transactionId());
    }

    @Test
    void scenario_metersDoNotAffectInquiry() {
        assertThat(service.inquireBill(ElectroCoMockService.SERVER_ERROR_METER).amountDue())
                .isEqualByComparingTo("100.00");
        assertThat(sleeps).isEmpty();
    }
}
