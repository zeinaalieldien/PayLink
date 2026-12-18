package com.paylink.paylink.billers.electrocoV2.v2;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2BillResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2ErrorResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentResponse;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** Real HTTP implementation of {@link ElectroCoV2Api}. Not used by the unit tests (no network). */
@Component
public class ElectroCoV2HttpApi implements ElectroCoV2Api {

    private final RestClient client;

    public ElectroCoV2HttpApi(
            @Value("${paylink.electroco.v2.base-url:http://localhost:8080/mock/electroco/api/v2}") String baseUrl,
            @Value("${paylink.electroco.v2.timeout-ms:10000}") long timeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(timeoutMs));
        factory.setReadTimeout(Duration.ofMillis(timeoutMs));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    @Override
    public V2BillResponse getBill(String meterId, Map<String, String> headers) {
        return call(() -> client.get().uri("/bills/{meterId}", meterId)
                .headers(h -> headers.forEach(h::set))
                .exchange((request, response) -> read(response, V2BillResponse.class)));
    }

    @Override
    public V2PaymentResponse postPayment(V2PaymentRequest body, Map<String, String> headers) {
        return call(() -> client.post().uri("/payments")
                .contentType(MediaType.APPLICATION_JSON)
                .headers(h -> headers.forEach(h::set))
                .body(body)
                .exchange((request, response) -> read(response, V2PaymentResponse.class)));
    }

    @Override
    public V2PaymentResponse getPayment(String merchantRef, Map<String, String> headers) {
        return call(() -> client.get().uri("/payments/{merchantRef}", merchantRef)
                .headers(h -> headers.forEach(h::set))
                .exchange((request, response) -> read(response, V2PaymentResponse.class)));
    }

    private static <T> T read(org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response,
            Class<T> type) throws java.io.IOException {
        if (response.getStatusCode().isError()) {
            V2ErrorResponse error = response.bodyTo(V2ErrorResponse.class);
            throw new ElectroCoV2Exception(HttpStatus.valueOf(response.getStatusCode().value()),
                    error == null || error.code() == null ? "BILLER_ERROR" : error.code(),
                    error == null || error.detail() == null ? "ElectroCo returned an error" : error.detail());
        }
        return response.bodyTo(type);
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (ResourceAccessException e) {
            throw new ElectroCoV2Exception(HttpStatus.GATEWAY_TIMEOUT, "BILLER_TIMEOUT",
                    "ElectroCo did not answer in time");
        }
    }
}
