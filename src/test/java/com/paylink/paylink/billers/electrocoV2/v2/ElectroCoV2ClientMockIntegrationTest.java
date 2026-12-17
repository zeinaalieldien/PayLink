package com.paylink.paylink.billers.electrocoV2.v2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.billers.electroco.mock.ElectroCoMockService;
import com.paylink.paylink.billers.electrocoV2.mock.ElectroCoV2MockService;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.BillInquiry;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.PaymentOrder;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.PaymentResult;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2BillResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentResponse;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Client and v2 mock wired together in memory (no HTTP, no Spring): proves both sides agree on field names,
 * piasters and the signature, and that the v1-shaped domain contract still works end to end.
 */
class ElectroCoV2ClientMockIntegrationTest {

    private static final String SECRET = "shared-secret";

    private ElectroCoV2Client client;

    @BeforeEach
    void setUp() {
        ElectroCoV2MockService mock = new ElectroCoV2MockService(
                new ElectroCoMockService(12_000), SECRET, 300);
        ElectroCoV2Api loopback = new ElectroCoV2Api() {
            @Override
            public V2BillResponse getBill(String meterId, Map<String, String> h) {
                return mock.inquireBill(meterId, h.get(ElectroCoV2Signer.TIMESTAMP_HEADER), h.get(ElectroCoV2Signer.SIGNATURE_HEADER));
            }

            @Override
            public V2PaymentResponse postPayment(V2PaymentRequest r, Map<String, String> h) {
                return mock.pay(r, h.get(ElectroCoV2Signer.TIMESTAMP_HEADER), h.get(ElectroCoV2Signer.SIGNATURE_HEADER));
            }

            @Override
            public V2PaymentResponse getPayment(String ref, Map<String, String> h) {
                return mock.getPayment(ref, h.get(ElectroCoV2Signer.TIMESTAMP_HEADER), h.get(ElectroCoV2Signer.SIGNATURE_HEADER));
            }
        };
        client = new ElectroCoV2Client(loopback, SECRET);
    }

    @Test
    void inquiry_then_pay350Egp_endToEnd() {
        BillInquiry bill = client.inquireBill("10000001");
        assertThat(bill.amountDue()).isEqualTo(new BigDecimal("350.00"));

        PaymentResult result = client.pay(new PaymentOrder("10000001", bill.amountDue(), "E2E-1"));

        assertThat(result.status()).isEqualTo("PAID");
        assertThat(result.amount()).isEqualTo(new BigDecimal("350.00"));
        assertThat(client.getPayment("E2E-1").transactionId()).isEqualTo(result.transactionId());
    }

    @Test
    void repeatedPayment_returnsTheSameTransaction() {
        PaymentResult first = client.pay(new PaymentOrder("10000003", new BigDecimal("89.50"), "E2E-2"));
        PaymentResult second = client.pay(new PaymentOrder("10000003", new BigDecimal("89.50"), "E2E-2"));

        assertThat(second.transactionId()).isEqualTo(first.transactionId());
    }

    @Test
    void refusedMeter_surfacesAs422() {
        assertThatThrownBy(() -> client.pay(new PaymentOrder("99999903", BigDecimal.TEN, "E2E-3")))
                .isInstanceOfSatisfying(ElectroCoV2Exception.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(ex.getErrorCode()).isEqualTo("PAYMENT_REFUSED");
                });
    }

    @Test
    void differentSecret_isRejectedByTheMock() {
        ElectroCoV2MockService mock = new ElectroCoV2MockService(new ElectroCoMockService(12_000), SECRET, 300);
        ElectroCoV2Client wrongKey = new ElectroCoV2Client(new ElectroCoV2Api() {
            @Override
            public V2BillResponse getBill(String m, Map<String, String> h) {
                return mock.inquireBill(m, h.get(ElectroCoV2Signer.TIMESTAMP_HEADER), h.get(ElectroCoV2Signer.SIGNATURE_HEADER));
            }

            @Override
            public V2PaymentResponse postPayment(V2PaymentRequest r, Map<String, String> h) {
                return null;
            }

            @Override
            public V2PaymentResponse getPayment(String r, Map<String, String> h) {
                return null;
            }
        }, "not-the-shared-secret");

        assertThatThrownBy(() -> wrongKey.inquireBill("10000001"))
                .isInstanceOfSatisfying(ElectroCoV2Exception.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo("INVALID_SIGNATURE"));
    }
}
