# Biller Integration (report section)

PayLink connects to mock ElectroCo (REST/JSON, v1 and v2), AquaCo (SOAP/XML) and TopUpNet (REST/JSON with callback) billers that run inside the application. Each has an adapter behind the BillerAdapter interface, and BillerAdapterFactory selects one by code. Amounts in the adapter interface are EGP; only the ElectroCo v2 client works in piasters.

Adapters use a 10-second default timeout and report failures as BillerIntegrationException. TopUpNet callbacks are processed once; a repeat is ignored and logged, and a conflicting result is rejected.

## Limitations
- Payment processing is not yet connected to the adapters.
- TopUpNet pending state is in memory. If the initial request times out, nothing is registered, so a later callback is rejected.
- AquaCo offers no status query, which affects re-querying Unknown payments.
- HTTP 5xx is not treated as an uncertain outcome.
- NetCo (optional) is not implemented.

## Lessons about AI
Claude produced working mocks and tests, but a review of the adapter code found five problems that had to be fixed: callbacks not registered, AquaCo fault reasons lost, inconsistent ElectroCo errors, no adapter selection, and a leftover instruction in the notes. Generated code needs to be checked against how the other classes use it.
