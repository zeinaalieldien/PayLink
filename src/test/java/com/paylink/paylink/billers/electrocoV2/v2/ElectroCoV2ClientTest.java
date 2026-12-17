package com.paylink.paylink.billers.electrocoV2.v2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.BillInquiry;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.PaymentOrder;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.PaymentResult;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2BillResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentResponse;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Plain unit tests of the v2 client with a fake ElectroCo API: no Spring, no network. */
class ElectroCoV2ClientTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");
    private final ElectroCoV2Signer signer = new ElectroCoV2Signer("test-secret");

    private final List<String> calls = new ArrayList<>();
    private V2PaymentRequest lastPaymentRequest;
    private Map<String, String> lastHeaders;
    private RuntimeException failure;
    private V2PaymentResponse nextPaymentResponse;

    private ElectroCoV2Client client;

    @BeforeEach
    void setUp() {
        calls.clear();
        lastPaymentRequest = null;
        lastHeaders = null;
        failure = null;
        nextPaymentResponse = new V2PaymentResponse("PAID", "ELC-1", "REF-1", "10000001", 35_000L, "EGP",
                "2026-12-15T10:00:01Z");
        ElectroCoV2Api fake = new ElectroCoV2Api() {
            @Override
            public V2BillResponse getBill(String meterId, Map<String, String> headers) {
                calls.add("GET /bills/" + meterId);
                lastHeaders = headers;
                maybeFail();
                return new V2BillResponse(meterId, "Ahmed Hassan", 35_000L, "EGP", "2026-11", "2026-12-31");
            }

            @Override
            public V2PaymentResponse postPayment(V2PaymentRequest request, Map<String, String> headers) {
                calls.add("POST /payments");
                lastPaymentRequest = request;
                lastHeaders = headers;
                maybeFail();
                return nextPaymentResponse;
            }

            @Override
            public V2PaymentResponse getPayment(String merchantRef, Map<String, String> headers) {
                calls.add("GET /payments/" + merchantRef);
                lastHeaders = headers;
                maybeFail();
                return nextPaymentResponse;
            }

            private void maybeFail() {
                if (failure != null) {
                    throw failure;
                }
            }
        };
        client = new ElectroCoV2Client(fake, signer, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private void assertError(Runnable call, HttpStatus status, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ElectroCoV2Exception.class, ex -> {
            assertThat(ex.getStatus()).isEqualTo(status);
            assertThat(ex.getErrorCode()).isEqualTo(code);
        });
    }

    // ---- field mapping ----

    @Test
    void inquireBill_mapsV2FieldsToDomainFields_andPiastersToEgp() {
        BillInquiry bill = client.inquireBill("10000001");

        assertThat(bill.meterNumber()).isEqualTo("10000001");
        assertThat(bill.customerName()).isEqualTo("Ahmed Hassan");
        assertThat(bill.amountDue()).isEqualTo(new BigDecimal("350.00"));
        assertThat(bill.currency()).isEqualTo("EGP");
        assertThat(bill.billingPeriod()).isEqualTo("2026-11");
        assertThat(bill.dueDate()).isEqualTo("2026-12-31");
    }

    @Test
    void pay_sendsV2FieldNamesAndPiasters_for350Egp() {
        client.pay(new PaymentOrder("10000001", new BigDecimal("350.00"), "REF-1"));

        assertThat(lastPaymentRequest).isEqualTo(new V2PaymentRequest("10000001", 35_000L, "REF-1"));
    }

    @Test
    void pay_mapsV2ResponseToDomainResult_withEgpAmount() {
        PaymentResult result = client.pay(new PaymentOrder("10000001", new BigDecimal("350.00"), "REF-1"));

        assertThat(result.status()).isEqualTo("PAID");
        assertThat(result.transactionId()).isEqualTo("ELC-1");
        assertThat(result.reference()).isEqualTo("REF-1");
        assertThat(result.meterNumber()).isEqualTo("10000001");
        assertThat(result.amount()).isEqualTo(new BigDecimal("350.00"));
        assertThat(result.currency()).isEqualTo("EGP");
        assertThat(result.paidAt()).isEqualTo("2026-12-15T10:00:01Z");
    }

    @Test
    void getPayment_requeriesByReference() {
        PaymentResult result = client.getPayment("REF-1");

        assertThat(calls).containsExactly("GET /payments/REF-1");
        assertThat(result.transactionId()).isEqualTo("ELC-1");
    }

    // ---- signing ----

    @Test
    void pay_signsEveryRequest_withTimestampAndHmac() {
        client.pay(new PaymentOrder("10000001", new BigDecimal("350.00"), "REF-1"));

        String timestamp = lastHeaders.get(ElectroCoV2Signer.TIMESTAMP_HEADER);
        assertThat(timestamp).isEqualTo(String.valueOf(NOW.getEpochSecond()));
        assertThat(signer.verify("POST", "/payments", timestamp,
                "meterId=10000001&amountPiasters=35000&merchantRef=REF-1",
                lastHeaders.get(ElectroCoV2Signer.SIGNATURE_HEADER))).isTrue();
    }

    @Test
    void inquiryAndStatusRequests_areSignedToo() {
        client.inquireBill("10000001");
        assertThat(signer.verify("GET", "/bills/10000001", lastHeaders.get(ElectroCoV2Signer.TIMESTAMP_HEADER), "",
                lastHeaders.get(ElectroCoV2Signer.SIGNATURE_HEADER))).isTrue();

        client.getPayment("REF-1");
        assertThat(signer.verify("GET", "/payments/REF-1", lastHeaders.get(ElectroCoV2Signer.TIMESTAMP_HEADER), "",
                lastHeaders.get(ElectroCoV2Signer.SIGNATURE_HEADER))).isTrue();
    }

    @Test
    void signature_dependsOnTheAmount() {
        client.pay(new PaymentOrder("10000001", new BigDecimal("350.00"), "REF-1"));
        String first = lastHeaders.get(ElectroCoV2Signer.SIGNATURE_HEADER);
        client.pay(new PaymentOrder("10000001", new BigDecimal("351.00"), "REF-1"));

        assertThat(lastHeaders.get(ElectroCoV2Signer.SIGNATURE_HEADER)).isNotEqualTo(first);
    }

    // ---- invalid input: rejected before any call ----

    @Test
    void invalidMeter_isRejectedWithoutCallingElectroCo() {
        for (String bad : new String[] {null, "", "abc", "1234567", "123456789", "../etc/x"}) {
            assertError(() -> client.inquireBill(bad), HttpStatus.BAD_REQUEST, "INVALID_METER_NUMBER");
            assertError(() -> client.pay(new PaymentOrder(bad, BigDecimal.TEN, "R")), HttpStatus.BAD_REQUEST,
                    "INVALID_METER_NUMBER");
        }
        assertThat(calls).isEmpty();
    }

    @Test
    void invalidAmount_isRejectedWithoutCallingElectroCo() {
        for (BigDecimal bad : new BigDecimal[] {null, BigDecimal.ZERO, new BigDecimal("-1"), new BigDecimal("10.005")}) {
            assertError(() -> client.pay(new PaymentOrder("10000001", bad, "R")), HttpStatus.BAD_REQUEST, "INVALID_AMOUNT");
        }
        assertThat(calls).isEmpty();
    }

    @Test
    void invalidReference_isRejectedWithoutCallingElectroCo() {
        for (String bad : new String[] {null, "", " ", "a b", "a/b", "a?b", "x".repeat(65)}) {
            assertError(() -> client.pay(new PaymentOrder("10000001", BigDecimal.TEN, bad)), HttpStatus.BAD_REQUEST,
                    "INVALID_REFERENCE");
            assertError(() -> client.getPayment(bad), HttpStatus.BAD_REQUEST, "INVALID_REFERENCE");
        }
        assertThat(calls).isEmpty();
    }

    @Test
    void nullOrder_isRejected() {
        assertError(() -> client.pay(null), HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY");
    }

    // ---- errors from ElectroCo ----

    @Test
    void billerErrorsAndTimeouts_propagateWithTheirStatusAndCode() {
        failure = new ElectroCoV2Exception(HttpStatus.UNPROCESSABLE_ENTITY, "PAYMENT_REFUSED", "refused");
        assertError(() -> client.pay(new PaymentOrder("10000001", BigDecimal.TEN, "R")),
                HttpStatus.UNPROCESSABLE_ENTITY, "PAYMENT_REFUSED");

        failure = new ElectroCoV2Exception(HttpStatus.GATEWAY_TIMEOUT, "BILLER_TIMEOUT", "slow");
        assertError(() -> client.pay(new PaymentOrder("10000001", BigDecimal.TEN, "R")),
                HttpStatus.GATEWAY_TIMEOUT, "BILLER_TIMEOUT");

        failure = new ElectroCoV2Exception(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "bad");
        assertError(() -> client.inquireBill("10000001"), HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE");
    }

    @Test
    void responseWithoutAmount_isInvalidBillerResponse() {
        nextPaymentResponse = new V2PaymentResponse("PAID", "ELC-1", "REF-1", "10000001", null, "EGP", "t");

        assertError(() -> client.pay(new PaymentOrder("10000001", BigDecimal.TEN, "REF-1")),
                HttpStatus.BAD_GATEWAY, "INVALID_BILLER_RESPONSE");
    }
}
