# Adapter pattern

## Problem
Billers differ: ElectroCo v2 uses signed JSON with piasters, AquaCo uses SOAP/XML, TopUpNet answers ACCEPTED and calls back later. Payment processing should not know these differences.

## Why it fits
One target interface, BillerAdapter, with one translator per biller. A protocol change stays behind it.

## Classes
| Class | Responsibility |
|---|---|
| BillerAdapter | Target interface: billerCode, inquire, submitPayment, queryStatus |
| ElectroCoV1Adapter | REST/JSON v1 (ELECTROCO_V1) |
| ElectroCoV2Adapter | Wraps the existing ElectroCoV2Client (ELECTROCO_V2) |
| AquaCoAdapter | Builds and parses SOAP (AQUACO) |
| TopUpNetAdapter | REST/JSON top-up, registers the pending callback (TOPUPNET) |
| BillerBillInquiry, BillerPaymentRequest, BillerPaymentResult | Common data, amounts in EGP |
| BillerIntegrationException | Common failure: biller code, error code, timeout flag |

ElectroCoV2Adapter is the textbook case (it converts one existing interface to another). The other three translate an HTTP protocol into the port, as in ports and adapters.

## Interaction
```mermaid
classDiagram
  class BillerAdapter { <<interface>> }
  BillerAdapter <|.. ElectroCoV1Adapter
  BillerAdapter <|.. ElectroCoV2Adapter
  BillerAdapter <|.. AquaCoAdapter
  BillerAdapter <|.. TopUpNetAdapter
  ElectroCoV2Adapter --> ElectroCoV2Client
  TopUpNetAdapter --> TopUpNetCallbackService
```
A caller picks an adapter, passes a BillerPaymentRequest, and receives a BillerPaymentResult or a BillerIntegrationException. **No payment processing code calls these adapters yet.**

## Code before
The adapters were written with the pattern from the start, so there is no version without it. The "before" shown here is the first ElectroCo v2 adapter, which let the biller's own exception escape:

```java
@Override public BillerPaymentResult submitPayment(BillerPaymentRequest r) {
    return map(client.pay(new PaymentOrder(r.customerIdentifier(), r.amount(), r.reference())));
}
```

## AI prompt and answer
The first adapter prompt was not saved (another account). The answer was the first version of the adapter package. For the review prompt and fix request, see [the prompt log](../prompt-log.md).

## Critique
- The first version leaked one biller's exception type, lost AquaCo fault codes and never registered TopUpNet callbacks.
- AquaCo has no status query and TopUpNet has no bill inquiry, so both throw UnsupportedOperationException. The interface is wider than some billers need.
- HTTP 5xx is not flagged as a timeout. If payment processing marks it Failed, it could refund a payment the biller received.

## Final code
```java
@Override public BillerPaymentResult submitPayment(BillerPaymentRequest r) {
    return map(execute(() -> client.pay(new PaymentOrder(r.customerIdentifier(), r.amount(), r.reference()))));
}

private <T> T execute(Supplier<T> call) {
    try { return call.get(); }
    catch (ElectroCoV2Exception e) {
        throw new BillerIntegrationException(billerCode(), e.getErrorCode(), e.getMessage(),
                "BILLER_TIMEOUT".equals(e.getErrorCode()), e);
    }
}
```
