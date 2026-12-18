package com.paylink.paylink.billers.electrocoV2.v2;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Request signing for ElectroCo API v2 (PROPOSED contract, see docs/electroco-v2-contract.md).
 *
 * signature = lowercase-hex( HMAC-SHA256( secret, METHOD + "\n" + PATH + "\n" + TIMESTAMP + "\n" + PAYLOAD ) )
 * - METHOD: upper-case HTTP method; PATH: API-relative path (e.g. /payments, /bills/10000001, /payments/REF-1)
 * - TIMESTAMP: Unix epoch seconds, sent in the X-ElectroCo-Timestamp header
 * - PAYLOAD: for POST /payments "meterId=..&amountPiasters=..&merchantRef=.."; empty for GET requests
 * The signature is sent in the X-ElectroCo-Signature header.
 */
public final class ElectroCoV2Signer {

    public static final String TIMESTAMP_HEADER = "X-ElectroCo-Timestamp";
    public static final String SIGNATURE_HEADER = "X-ElectroCo-Signature";

    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;

    public ElectroCoV2Signer(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("ElectroCo v2 signing secret must not be blank");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public static String canonicalString(String method, String path, String timestamp, String payload) {
        return method.toUpperCase() + "\n" + path + "\n" + timestamp + "\n" + (payload == null ? "" : payload);
    }

    /** The signed payload of POST /payments. Null fields become empty strings. */
    public static String paymentPayload(V2PaymentRequest request) {
        if (request == null) {
            return "";
        }
        return "meterId=" + nullToEmpty(request.meterId())
                + "&amountPiasters=" + (request.amountPiasters() == null ? "" : request.amountPiasters())
                + "&merchantRef=" + nullToEmpty(request.merchantRef());
    }

    public String sign(String method, String path, String timestamp, String payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            byte[] digest = mac.doFinal(
                    canonicalString(method, path, timestamp, payload).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("Cannot compute ElectroCo v2 signature", e);
        }
    }

    /** Constant-time comparison. */
    public boolean verify(String method, String path, String timestamp, String payload, String signature) {
        if (signature == null) {
            return false;
        }
        String expected = sign(method, path, timestamp, payload);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
