package com.paylink.paylink.billers.topupnet.mock;

import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.TopUpRequest;
import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.TopUpResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints of the TopUpNet (mobile top-up) MOCK server, API v1.
 * Base path: /mock/topupnet/api/v1
 */
@RestController
@RequestMapping("/mock/topupnet/api/v1")
@ConditionalOnProperty(prefix = "paylink.mock.topupnet", name = "enabled", havingValue = "true", matchIfMissing = true)
public class TopUpNetMockController {

    private final TopUpNetMockService service;

    public TopUpNetMockController(TopUpNetMockService service) {
        this.service = service;
    }

    /** Replies "ACCEPTED" immediately; the final result arrives later on the callback URL. */
    @PostMapping("/topups")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public TopUpResponse topUp(@RequestBody TopUpRequest request) {
        return service.accept(request);
    }

    @GetMapping("/topups/{reference}")
    public TopUpResponse getTopUp(@PathVariable("reference") String reference) {
        return service.getTopUp(reference);
    }

    /**
     * MOCK-ONLY control endpoint: fire the callback for this top-up right now instead of
     * waiting for the configured delay. Calling it again re-sends the final result (a duplicate callback).
     */
    @PostMapping("/topups/{reference}/callback")
    public TopUpResponse triggerCallback(@PathVariable("reference") String reference) {
        return service.triggerCallback(reference);
    }
}
