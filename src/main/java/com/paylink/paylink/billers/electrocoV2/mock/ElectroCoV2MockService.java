package com.paylink.paylink.billers.electrocoV2.mock;

import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.BillInquiryResponse;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentRequest;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentResponse;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockException;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockService;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoPiasters;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2BillResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Exception;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Signer;
import java.math.BigDecimal;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * ElectroCo v2 MOCK. It checks the request signature, translates v2 (new names, piasters) to the v1 mock
 * logic and back. The v1 mock service is reused unchanged, so scenario meters, idempotency and the slow
 * meter behave exactly as in v1.
 */
@Service
@ConditionalOnProperty(prefix = "paylink.mock.electroco", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ElectroCoV2MockService {

    private final ElectroCoMockService v1;
    private final ElectroCoV2Signer signer;
    private final long toleranceSeconds;
    private final Clock clock;

    @Autowired
    public ElectroCoV2MockService(ElectroCoMockService v1,
            @Value("${paylink.electroco.v2.signing-secret:paylink-dev-electroco-v2-secret}") String signingSecret,
            @Value("${paylink.mock.electroco.v2.timestamp-tolerance-seconds:300}") long toleranceSeconds) {
        this(v1, new ElectroCoV2Signer(signingSecret), toleranceSeconds, Clock.systemUTC());
    }

    ElectroCoV2MockService(ElectroCoMockService v1, ElectroCoV2Signer signer, long toleranceSeconds, Clock clock) {
        this.v1 = v1;
        this.signer = signer;
        this.toleranceSeconds = toleranceSeconds;
        this.clock = clock;
    }

    public V2BillResponse inquireBill(String meterId, String timestamp, String signature) {
        authenticate("GET", "/bills/" + meterId, "", timestamp, signature);
        BillInquiryResponse bill = translating(() -> v1.inquireBill(meterId));
        return new V2BillResponse(bill.meterNumber(), bill.customerName(), ElectroCoPiasters.toPiasters(bill.amountDue()),
                bill.currency(), bill.billingPeriod(), bill.dueDate());
    }

    public V2PaymentResponse pay(V2PaymentRequest request, String timestamp, String signature) {
        authenticate("POST", "/payments", ElectroCoV2Signer.paymentPayload(request), timestamp, signature);
        PaymentRequest v1Request = request == null ? null : new PaymentRequest(request.meterId(),
                request.amountPiasters() == null ? null : BigDecimal.valueOf(request.amountPiasters(), 2),
                request.merchantRef());
        return toV2(translating(() -> v1.pay(v1Request)));
    }

    public V2PaymentResponse getPayment(String merchantRef, String timestamp, String signature) {
        authenticate("GET", "/payments/" + merchantRef, "", timestamp, signature);
        return toV2(translating(() -> v1.getPayment(merchantRef)));
    }

    private void authenticate(String method, String path, String payload, String timestamp, String signature) {
        if (timestamp == null || timestamp.isBlank() || signature == null || signature.isBlank()) {
            throw unauthorized("MISSING_SIGNATURE", "X-ElectroCo-Timestamp and X-ElectroCo-Signature headers are required");
        }
        long sentAt;
        try {
            sentAt = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            throw unauthorized("INVALID_TIMESTAMP", "Timestamp must be Unix epoch seconds");
        }
        if (Math.abs(clock.instant().getEpochSecond() - sentAt) > toleranceSeconds) {
            throw unauthorized("STALE_TIMESTAMP", "Timestamp is outside the allowed window");
        }
        if (!signer.verify(method, path, timestamp, payload, signature)) {
            throw unauthorized("INVALID_SIGNATURE", "Request signature does not match");
        }
    }

    private static V2PaymentResponse toV2(PaymentResponse p) {
        return new V2PaymentResponse(p.status(), p.transactionId(), p.reference(), p.meterNumber(),
                ElectroCoPiasters.toPiasters(p.amount()), p.currency(), p.paidAt());
    }

    /** Runs the v1 logic and re-labels its errors as v2 errors (same status and code). */
    private static <T> T translating(java.util.function.Supplier<T> call) {
        try {
            return call.get();
        } catch (ElectroCoMockException e) {
            throw new ElectroCoV2Exception(e.getStatus(), e.getErrorCode(), e.getMessage());
        }
    }

    private static ElectroCoV2Exception unauthorized(String code, String message) {
        return new ElectroCoV2Exception(HttpStatus.UNAUTHORIZED, code, message);
    }
}
