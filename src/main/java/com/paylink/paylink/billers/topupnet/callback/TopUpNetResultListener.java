package com.paylink.paylink.billers.topupnet.callback;

/**
 * Extension point for the Payment Processing module. It is called exactly ONCE per top-up, when its
 * first valid callback arrives (SUCCESS or FAILED); duplicate callbacks never reach it.
 * If it throws, the callback is answered with HTTP 500 and the top-up stays pending,
 * so TopUpNet's retry of the same callback is processed again.
 */
public interface TopUpNetResultListener {

    void onFinalResult(String reference, String transactionId, String status);
}
