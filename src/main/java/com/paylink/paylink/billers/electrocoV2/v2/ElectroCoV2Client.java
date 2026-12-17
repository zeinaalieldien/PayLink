package com.paylink.paylink.billers.electrocoV2.v2;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.BillInquiry;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.PaymentOrder;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.PaymentResult;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2BillResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentResponse;
import java.time.Clock;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * The ONLY place that knows ElectroCo changed to API v2. The rest of PayLink calls this class with v1-shaped
 * domain objects (EGP amounts, meterNumber/reference names); this class converts to the v2 wire format
 * (new field names, piasters), signs every request, and converts the answer back.
 */
@Service
public class ElectroCoV2Client {

    private static final Pattern METER_FORMAT = Pattern.compile("\\d{8}");
    /** Letters, digits, dot, underscore, hyphen: safe in a URL path, so the signed path equals the sent path. */
    private static final Pattern REFERENCE_FORMAT = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final ElectroCoV2Api api;
    private final ElectroCoV2Signer signer;
    private final Clock clock;

    @Autowired
    public ElectroCoV2Client(ElectroCoV2Api api,
            @Value("${paylink.electroco.v2.signing-secret:paylink-dev-electroco-v2-secret}") String signingSecret) {
        this(api, new ElectroCoV2Signer(signingSecret), Clock.systemUTC());
    }

    /** Used by tests so the timestamp is deterministic. */
    ElectroCoV2Client(ElectroCoV2Api api, ElectroCoV2Signer signer, Clock clock) {
        this.api = api;
        this.signer = signer;
        this.clock = clock;
    }

    public BillInquiry inquireBill(String meterNumber) {
        requireMeter(meterNumber);
        V2BillResponse bill = api.getBill(meterNumber, signedHeaders("GET", "/bills/" + meterNumber, ""));
        return new BillInquiry(bill.meterId(), bill.subscriberName(), ElectroCoPiasters.toEgp(bill.amountDuePiasters()),
                bill.currencyCode(), bill.period(), bill.dueOn());
    }

    public PaymentResult pay(PaymentOrder order) {
        if (order == null) {
            throw badRequest("INVALID_REQUEST_BODY", "Payment order is required");
        }
        requireMeter(order.meterNumber());
        requireReference(order.reference());
        long piasters = ElectroCoPiasters.toPiasters(order.amount());

        V2PaymentRequest request = new V2PaymentRequest(order.meterNumber(), piasters, order.reference());
        V2PaymentResponse response = api.postPayment(request,
                signedHeaders("POST", "/payments", ElectroCoV2Signer.paymentPayload(request)));
        return toResult(response);
    }

    /** Re-query a payment by its reference (for payments left Unknown after a timeout). */
    public PaymentResult getPayment(String reference) {
        requireReference(reference);
        return toResult(api.getPayment(reference, signedHeaders("GET", "/payments/" + reference, "")));
    }

    private Map<String, String> signedHeaders(String method, String path, String payload) {
        String timestamp = String.valueOf(clock.instant().getEpochSecond());
        return Map.of(
                ElectroCoV2Signer.TIMESTAMP_HEADER, timestamp,
                ElectroCoV2Signer.SIGNATURE_HEADER, signer.sign(method, path, timestamp, payload));
    }

    private static PaymentResult toResult(V2PaymentResponse r) {
        return new PaymentResult(r.outcome(), r.electroTxnId(), r.merchantRef(), r.meterId(),
                ElectroCoPiasters.toEgp(r.amountPiasters()), r.currencyCode(), r.settledAt());
    }

    private static void requireMeter(String meterNumber) {
        if (meterNumber == null || !METER_FORMAT.matcher(meterNumber).matches()) {
            throw badRequest("INVALID_METER_NUMBER", "Meter number must be exactly 8 digits");
        }
    }

    private static void requireReference(String reference) {
        if (reference == null || !REFERENCE_FORMAT.matcher(reference).matches()) {
            throw badRequest("INVALID_REFERENCE",
                    "Reference is required: 1 to 64 characters from A-Z a-z 0-9 . _ -");
        }
    }

    private static ElectroCoV2Exception badRequest(String code, String message) {
        return new ElectroCoV2Exception(HttpStatus.BAD_REQUEST, code, message);
    }
}
