# Testing: Biller Integration

## Inventory (test methods counted in the source)
| Area | Tests |
|---|---|
| ElectroCo v1 mock | 26 |
| ElectroCo v2 (client, signer, piasters, mock) | 48 |
| AquaCo mock and XML parser | 37 |
| TopUpNet mock and callback | 52 |
| Adapters and factory (in the fix ZIP) | 5 |

## Recorded results
- A tool report dated 17 Dec (Java 25 upgrade) says 163 of 164 passed; the error was contextLoads, which needs MySQL. This was before the adapters, on a different Java version.
- Saved Surefire reports show 42 ElectroCo v2 tests passing (16 Dec).
- The 5 adapter tests were added on 17 Dec. The CI pipeline on the pull request records their result.

## Hard cases (brief 2.7): what these tests cover
| Case | Covered here | Still needed |
|---|---|---|
| 2 ElectroCo takes 12 s | Slow meter in the mock; adapter converts a timeout | Unknown state, money held, customer told |
| 3 AquaCo refuses | Mock returns AQ-3003; adapter keeps the code | Failed state, hold released, SMS |
| 6 TopUpNet calls back twice | Duplicate and concurrent callbacks ignored | Payment completes once, end to end |
| 8 New biller added | Factory picks up new adapter beans | A test or demonstration |

The other hard cases belong to other modules.

## Gaps
No test runs an adapter against its real mock except the ElectroCo v2 client integration test. No tests for ElectroCoV1Adapter. No coverage tool (such as JaCoCo) is configured in pom.xml, so the 70% target is not measured. These notes make no test-first (TDD) claim; the commit history is the record.

## Run
    .\mvnw.cmd "-Dtest=BillerAdapter*Test" test
    .\mvnw.cmd clean test
