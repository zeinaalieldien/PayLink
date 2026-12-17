# PayLink biller adapters

These files implement the adapter boundary requested by the project architecture. Copy the whole `adapter` package into:

`src/main/java/com/paylink/paylink/billers/adapter/`

## Included adapters

- `ElectroCoV1Adapter`: REST/JSON v1 mock (`/mock/electroco/api/v1`). Kept as a separate implementation only if the legacy v1 integration must remain available.
- `ElectroCoV2Adapter`: delegates to the existing `ElectroCoV2Client`. It does not duplicate signing, field renaming, or EGP/piaster conversion.
- `AquaCoAdapter`: SOAP/XML `/mock/aquaco/soap` integration.
- `TopUpNetAdapter`: REST/JSON asynchronous top-up. It returns `ACCEPTED` initially; final status continues to arrive through the existing `TopUpNetCallbackController` and `TopUpNetCallbackService`.

All amounts crossing this adapter boundary are EGP (`BigDecimal`). The ElectroCo v2 client handles piaster conversion internally.

## Configuration defaults

```properties
paylink.electroco.v1.base-url=http://localhost:8080/mock/electroco/api/v1
paylink.electroco.v1.timeout-ms=10000
paylink.electroco.v2.base-url=http://localhost:8080/mock/electroco/api/v2
paylink.electroco.v2.timeout-ms=10000
paylink.aquaco.base-url=http://localhost:8080/mock/aquaco
paylink.aquaco.timeout-ms=10000
paylink.topupnet.base-url=http://localhost:8080/mock/topupnet/api/v1
paylink.topupnet.timeout-ms=10000
```

The v2 properties are already consumed by the existing `ElectroCoV2HttpApi`; do not duplicate or replace that class.

## Contract limitations / integration notes

- AquaCo's supplied SOAP mock exposes bill inquiry and payment only; its adapter deliberately reports status lookup as unsupported.
- TopUpNet is prepaid and has no bill-inquiry operation; its `inquire` method deliberately reports unsupported. Supply a callback URL when submitting a top-up. The existing callback endpoint is `/api/billers/topupnet/callback`.
- The common interface has `inquire`, `submitPayment`, and `queryStatus` so synchronous billers and status-requery workflows can share one port. The operations not offered by a particular mock are explicitly unsupported rather than fabricated.
- `billerCode()` values are `ELECTROCO_V1`, `ELECTROCO_V2`, `AQUACO`, and `TOPUPNET`. Payment Processing should select the adapter by this key (or inject a registry/map); injecting a single `BillerAdapter` directly is ambiguous because four Spring beans implement it.
- This package is an isolated adapter layer. It does not change Payment Processing, wallet logic, callback handling, or the mock servers.

## Important V1/V2 decision

The project files contain both the v1 ElectroCo mock and the v2 client/mock. The project brief does not clearly state that both versions must be active simultaneously. Keep both adapter classes if the team needs backward compatibility or wants to test both. If v2 replaces v1 completely, configure only `ELECTROCO_V2` for production routing; the v1 adapter can remain for compatibility/testing or be omitted later.
