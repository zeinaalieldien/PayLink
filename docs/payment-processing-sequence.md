
# Payment Processing Sequence

## 1. Overview

This document describes how PayLink processes a bill payment, from the customer's request to the final payment result.

The payment flow includes validation, fraud checks, wallet operations, communication with the external biller, and payment status updates.

## 2. Main Participants

- **Customer:** Starts a payment request.
- **Payment Controller:** Receives the HTTP request and identifies the authenticated customer.
- **Payment Service:** Coordinates payment processing.
- **Biller Catalog:** Validates the selected biller, service, and customer inputs.
- **Fraud Checks:** Evaluates the request against the configured fraud rules.
- **Wallet Module:** Holds, settles, releases, or refunds funds.
- **Biller Integration:** Sends payment requests to the external biller and handles its response.
- **Payment Database:** Stores payment records, status history, and related data.
- **Status Event Publisher:** Represents the payment status event publication point. The inspected implementation publishes `PaymentStatusChangedEvent`; a customer-facing notification delivery listener has not been confirmed.

## 3. Successful Payment

1. The customer sends a payment request with an `Idempotency-Key`.
2. The controller obtains the authenticated customer's ID and calls the payment service.
3. The payment service checks whether the same customer and idempotency key already have a payment.
4. The biller catalog validates the biller, service, and request inputs.
5. Fraud checks evaluate the payment.
6. The payment record is created and saved.
7. The wallet module holds the required funds.
8. The payment moves to `FUNDS_HELD`, then `SENT_TO_BILLER`.
9. The biller integration sends the payment request.
10. If the biller confirms success, the wallet hold is settled.
11. The payment moves to `COMPLETED`, and a status event is published.

## 4. Confirmed Failure

If the biller confirms that the payment failed:

1. The payment moves to `FAILED`.
2. PayLink releases the held wallet funds.
3. After the release succeeds, the payment moves to `REFUNDED`.
4. Payment status events are published for the status changes.

## 5. Timeout and UNKNOWN

A timeout does not prove that the biller rejected the payment.

If the biller response is missing, empty, or an exception occurs during dispatch:

1. PayLink treats the result as `TIMEOUT_OR_UNKNOWN`.
2. The payment moves to `UNKNOWN`.
3. The wallet funds remain held.
4. A retry can query the biller's payment status if status inquiry is supported.
5. A later success result completes the payment and settles the wallet hold.
6. A later failure result marks the payment as failed and releases the held funds.
7. If the result remains unknown after the configured retries, the payment is escalated for reconciliation.

TopUpNet can also send an asynchronous callback. Its callback handler forwards the result to `UnknownPaymentRetryService`.

## 6. Sequence Diagram

```mermaid
sequenceDiagram
    autonumber
    actor Customer
    participant Controller as Payment Controller
    participant Service as Payment Service
    participant Catalog as Biller Catalog
    participant Fraud as Fraud Checks
    participant Wallet as Wallet Module
    participant Biller as Biller Integration
    participant DB as Payment Database
    participant Events as Status Event Publisher

    Customer->>Controller: POST /api/payments + Idempotency-Key
    Controller->>Service: processPayment(customerId, request, key)

    Service->>DB: Find payment by customerId + key
    alt Existing request with same payload
        DB-->>Service: Existing payment
        Service-->>Controller: Original payment response
        Controller-->>Customer: Existing payment result
    else New request
        Service->>Catalog: Validate biller, service, and inputs
        Catalog-->>Service: Validation result

        Service->>Fraud: checkPayment(context)
        alt Fraud check rejected
            Fraud-->>Service: FraudCheckException
            Service-->>Controller: Reject request
            Controller-->>Customer: Error response
        else Fraud checks passed
            Fraud-->>Service: Accepted

            Service->>DB: Create payment (INITIATED)
            DB-->>Service: Payment record

            Service->>Wallet: Hold funds
            alt Wallet hold fails
                Wallet-->>Service: Hold failure
                Service->>DB: Mark payment REJECTED
                Service->>Events: Publish status event
                Service-->>Controller: Payment error
                Controller-->>Customer: Error response
            else Wallet hold succeeds
                Wallet-->>Service: Hold transaction ID
                Service->>DB: Save FUNDS_HELD
                Service->>DB: Save SENT_TO_BILLER
                Service->>Events: Publish status events

                Service->>Biller: Dispatch payment request
                alt Biller confirms success
                    Biller-->>Service: SUCCEEDED
                    Service->>Wallet: Settle hold with fee
                    Wallet-->>Service: Settlement transaction ID
                    Service->>DB: Save COMPLETED
                    Service->>Events: Publish status event
                    Service-->>Controller: Completed payment response
                    Controller-->>Customer: Payment completed
                else Biller confirms failure
                    Biller-->>Service: FAILED
                    Service->>DB: Save FAILED
                    Service->>Wallet: Release held funds
                    Wallet-->>Service: Release transaction ID
                    Service->>DB: Save REFUNDED
                    Service->>Events: Publish status events
                    Service-->>Controller: Failed/refunded payment response
                    Controller-->>Customer: Payment failed; funds released
                else Timeout or uncertain result
                    Biller--xService: Timeout, empty response, or exception
                    Service->>DB: Save UNKNOWN and retry time
                    Note over Service,Wallet: Held funds are not released
                    Service->>Events: Publish status event
                    Service-->>Controller: UNKNOWN payment response
                    Controller-->>Customer: Payment status is unknown

                    opt Later status inquiry or asynchronous callback
                        Service->>Biller: Query payment status
                        alt Later success confirmation
                            Biller-->>Service: SUCCEEDED
                            Service->>Wallet: Settle held funds
                            Wallet-->>Service: Settlement confirmation
                            Service->>DB: Save COMPLETED
                            Service->>Events: Publish status event
                        else Later failure confirmation
                            Biller-->>Service: FAILED
                            Service->>DB: Save FAILED
                            Service->>Wallet: Release held funds
                            Wallet-->>Service: Release confirmation
                            Service->>DB: Save REFUNDED
                            Service->>Events: Publish status events
                        else Still unknown
                            Biller-->>Service: TIMEOUT_OR_UNKNOWN
                            Service->>DB: Schedule retry or escalate for reconciliation
                        end
                    end
                end
            end
        end
    end
```

## 7. Implementation Notes

- The payment controller endpoint is `POST /api/payments`.
- The controller requires the `Idempotency-Key` request header.
- The payment service performs idempotency checks before payment side effects.
- Fraud checks run before payment creation and wallet holding.
- The external biller call is made outside the payment lifecycle database transaction.
- Payment lifecycle operations record status history and audit events.
- `PaymentStatusChangedEvent` is published when payment statuses change.
- The inspected code does not establish that these events are delivered as customer-facing notifications.

## 8. Main Implementation Files

- `payment/controller/PaymentController.java`
- `payment/service/PaymentProcessingService.java`
- `payment/service/PaymentLifecycleService.java`
- `payment/fraud/FraudCheckService.java`
- `payment/retry/UnknownPaymentRetryService.java`
- `payment/retry/UnknownPaymentRetryStore.java`
- `payment/retry/PaymentRetryPolicy.java`
- `payment/event/PaymentStatusChangedEvent.java`
- `billers/topupnet/callback/TopUpNetCallbackController.java`
- `billers/topupnet/callback/TopUpNetResultListener.java`
- `payment/service/TopUpNetPaymentCallbackHandler.java`
