package com.paylink.paylink.billers.electroco.mock;

import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.BillInquiryResponse;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentRequest;
import com.paylink.paylink.billers.electroco.mock.ElectroCoMockDtos.PaymentResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints of the ElectroCo (electricity) MOCK server, API v1.
 * Base path: /mock/electroco/api/v1
 */
@RestController
@RequestMapping("/mock/electroco/api/v1")
@ConditionalOnProperty(prefix = "paylink.mock.electroco", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ElectroCoMockController {

    private final ElectroCoMockService service;

    public ElectroCoMockController(ElectroCoMockService service) {
        this.service = service;
    }

    @GetMapping("/bills/{meterNumber}")
    public BillInquiryResponse inquireBill(@PathVariable("meterNumber") String meterNumber) {
        return service.inquireBill(meterNumber);
    }

    @PostMapping("/payments")
    public PaymentResponse pay(@RequestBody PaymentRequest request) {
        return service.pay(request);
    }

    @GetMapping("/payments/{reference}")
    public PaymentResponse getPayment(@PathVariable("reference") String reference) {
        return service.getPayment(reference);
    }
}
