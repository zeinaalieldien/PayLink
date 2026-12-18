package com.paylink.paylink.billers.electrocoV2.v2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import org.junit.jupiter.api.Test;

/** Plain unit tests of the HMAC-SHA256 request signing. Expected values were computed independently (Python hmac). */
class ElectroCoV2SignerTest {

    private static final String TS = "1765800000";
    private final ElectroCoV2Signer signer = new ElectroCoV2Signer("test-secret");

    @Test
    void paymentPayload_isCanonical() {
        V2PaymentRequest request = new V2PaymentRequest("10000001", 35_000L, "REF-1");

        assertThat(ElectroCoV2Signer.paymentPayload(request))
                .isEqualTo("meterId=10000001&amountPiasters=35000&merchantRef=REF-1");
        assertThat(ElectroCoV2Signer.paymentPayload(new V2PaymentRequest(null, null, null)))
                .isEqualTo("meterId=&amountPiasters=&merchantRef=");
        assertThat(ElectroCoV2Signer.paymentPayload(null)).isEmpty();
    }

    @Test
    void canonicalString_isMethodPathTimestampPayload() {
        assertThat(ElectroCoV2Signer.canonicalString("post", "/payments", TS, "x"))
                .isEqualTo("POST\n/payments\n1765800000\nx");
        assertThat(ElectroCoV2Signer.canonicalString("GET", "/bills/1", TS, null))
                .isEqualTo("GET\n/bills/1\n1765800000\n");
    }

    @Test
    void sign_matchesKnownHmacSha256Vectors() {
        assertThat(signer.sign("POST", "/payments", TS, "meterId=10000001&amountPiasters=35000&merchantRef=REF-1"))
                .isEqualTo("20e2005b6bc76c37b232bfe9f365e2a27ea01afae9e9f9e75c06aed6c41ef865");
        assertThat(signer.sign("GET", "/bills/10000001", TS, ""))
                .isEqualTo("e31c6ac762656b1fb83fd162d4eea90a337ba3329a832f409eb5a7b0621d928c");
    }

    @Test
    void verify_acceptsCorrectSignature() {
        String signature = signer.sign("POST", "/payments", TS, "p");

        assertThat(signer.verify("POST", "/payments", TS, "p", signature)).isTrue();
    }

    @Test
    void verify_rejectsAnyChange() {
        String signature = signer.sign("POST", "/payments", TS, "amountPiasters=100");

        assertThat(signer.verify("GET", "/payments", TS, "amountPiasters=100", signature)).isFalse();
        assertThat(signer.verify("POST", "/payments/x", TS, "amountPiasters=100", signature)).isFalse();
        assertThat(signer.verify("POST", "/payments", "1765800001", "amountPiasters=100", signature)).isFalse();
        assertThat(signer.verify("POST", "/payments", TS, "amountPiasters=200", signature)).isFalse();
        assertThat(new ElectroCoV2Signer("other-secret").verify("POST", "/payments", TS, "amountPiasters=100", signature)).isFalse();
        assertThat(signer.verify("POST", "/payments", TS, "amountPiasters=100", null)).isFalse();
        assertThat(signer.verify("POST", "/payments", TS, "amountPiasters=100", "")).isFalse();
        assertThat(signer.verify("POST", "/payments", TS, "amountPiasters=100", signature.toUpperCase())).isFalse();
    }

    @Test
    void blankSecret_isRejected() {
        assertThatThrownBy(() -> new ElectroCoV2Signer(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ElectroCoV2Signer(null)).isInstanceOf(IllegalArgumentException.class);
    }
}
