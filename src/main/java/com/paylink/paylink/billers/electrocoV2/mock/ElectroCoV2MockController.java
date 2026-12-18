package com.paylink.paylink.billers.electrocoV2.mock;

import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2BillResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentRequest;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Dtos.V2PaymentResponse;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Signer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints of the ElectroCo (electricity) MOCK server, API v2: new field names, amounts in piasters,
 * every request signed. Base path: /mock/electroco/api/v2. (v1 stays available at /mock/electroco/api/v1.)
 */
@RestController
@RequestMapping("/mock/electroco/api/v2")
@ConditionalOnProperty(prefix = "paylink.mock.electroco", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ElectroCoV2MockController {

    private final ElectroCoV2MockService service;

    public ElectroCoV2MockController(ElectroCoV2MockService service) {
        this.service = service;
    }

    @GetMapping("/bills/{meterId}")
    public V2BillResponse inquireBill(@PathVariable("meterId") String meterId,
            @RequestHeader(name = ElectroCoV2Signer.TIMESTAMP_HEADER, required = false) String timestamp,
            @RequestHeader(name = ElectroCoV2Signer.SIGNATURE_HEADER, required = false) String signature) {
        return service.inquireBill(meterId, timestamp, signature);
    }

    @PostMapping("/payments")
    public V2PaymentResponse pay(@RequestBody V2PaymentRequest request,
            @RequestHeader(name = ElectroCoV2Signer.TIMESTAMP_HEADER, required = false) String timestamp,
            @RequestHeader(name = ElectroCoV2Signer.SIGNATURE_HEADER, required = false) String signature) {
        return service.pay(request, timestamp, signature);
    }

    @GetMapping("/payments/{merchantRef}")
    public V2PaymentResponse getPayment(@PathVariable("merchantRef") String merchantRef,
            @RequestHeader(name = ElectroCoV2Signer.TIMESTAMP_HEADER, required = false) String timestamp,
            @RequestHeader(name = ElectroCoV2Signer.SIGNATURE_HEADER, required = false) String signature) {
        return service.getPayment(merchantRef, timestamp, signature);
    }
}
