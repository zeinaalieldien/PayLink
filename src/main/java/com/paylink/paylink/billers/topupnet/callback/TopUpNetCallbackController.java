package com.paylink.paylink.billers.topupnet.callback;

import com.paylink.paylink.billers.topupnet.callback.TopUpNetCallbackDtos.CallbackRequest;
import com.paylink.paylink.billers.topupnet.callback.TopUpNetCallbackDtos.CallbackResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint TopUpNet calls with the final result of a top-up.
 * Base path: /api/billers/topupnet. Give TopUpNet {host}/api/billers/topupnet/callback as callbackUrl.
 */
@RestController
@RequestMapping("/api/billers/topupnet")
public class TopUpNetCallbackController {

    private final TopUpNetCallbackService service;

    public TopUpNetCallbackController(TopUpNetCallbackService service) {
        this.service = service;
    }

    @PostMapping("/callback")
    public CallbackResponse receiveCallback(@RequestBody CallbackRequest request) {
        return service.handleCallback(request);
    }
}
