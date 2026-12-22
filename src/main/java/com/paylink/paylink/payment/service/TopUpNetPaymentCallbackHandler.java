```java
package com.paylink.paylink.payment.service;

import com.paylink.paylink.billers.topupnet.callback.TopUpNetResultListener;
import com.paylink.paylink.payment.retry.UnknownPaymentRetryService;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Connects TopUpNet asynchronous callbacks to {@link UnknownPaymentRetryService}
 * so completed/failed callbacks settle or release held funds idempotently.
 */
@Component
public class TopUpNetPaymentCallbackHandler implements TopUpNetResultListener {

    private final UnknownPaymentRetryService unknownPaymentRetryService;

    public TopUpNetPaymentCallbackHandler(
            @Lazy UnknownPaymentRetryService unknownPaymentRetryService) {
        this.unknownPaymentRetryService = unknownPaymentRetryService;
    }

    @Override
    public void onFinalResult(String reference, String transactionId, String status) {
        unknownPaymentRetryService.applyAsyncCallbackOutcome(reference, transactionId, status);
    }
}
```