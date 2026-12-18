# Change request: ElectroCo API v2

## The change
New field names, amounts in piasters, signed requests (HMAC-SHA256).

## v2 files (paths under src/main/java/com/paylink/paylink/billers/)
- electrocoV2/v2/: ElectroCoPiasters, ElectroCoV2Api, ElectroCoV2Client, ElectroCoV2Dtos, ElectroCoV2Exception, ElectroCoV2HttpApi, ElectroCoV2Signer
- electrocoV2/mock/: ElectroCoV2MockController, ElectroCoV2MockExceptionHandler, ElectroCoV2MockService
- adapter/ElectroCoV2Adapter

Tests (under src/test/java/com/paylink/paylink/billers/):
- electrocoV2/v2/: ElectroCoPiastersTest, ElectroCoV2ClientMockIntegrationTest, ElectroCoV2ClientTest, ElectroCoV2SignerTest
- electrocoV2/mock/: ElectroCoV2MockControllerTest, ElectroCoV2MockServiceTest

## Other modules unchanged?
v1 and v2 are in separate packages. The ElectroCo v1 files are dated 15 December and the v2 files 16 December, so the v1 files show no later edit. File dates are limited evidence; the pull request file list is the fuller record.

## Open issue
The adapter codes are ELECTROCO_V1 and ELECTROCO_V2. Moving customers to v2 means changing the code that callers or the catalog use, which is outside the ElectroCo integration. A single stable code (ELECTROCO) with the version chosen by configuration would avoid this. Not implemented.
