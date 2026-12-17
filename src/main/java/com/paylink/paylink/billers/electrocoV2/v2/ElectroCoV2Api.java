package com.paylink.paylink.billers.electrocoV2.v2;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2BillResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentResponse;
import java.util.Map;

/**
 * The raw ElectroCo v2 HTTP API (wire format, already signed). Implementations throw
 * {@link ElectroCoV2Exception} for error responses and timeouts. Tests replace it with a fake,
 * so no network is needed.
 */
public interface ElectroCoV2Api {

    V2BillResponse getBill(String meterId, Map<String, String> headers);

    V2PaymentResponse postPayment(V2PaymentRequest request, Map<String, String> headers);

    V2PaymentResponse getPayment(String merchantRef, Map<String, String> headers);
}
