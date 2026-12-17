package com.paylink.paylink.billers.aquaco.mock;

import com.paylink.paylink.billers.aquaco.mock.AquaCoMockDtos.SoapRequest;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The single SOAP-style endpoint of the AquaCo (water) MOCK: POST /mock/aquaco/soap.
 * The operation is chosen by the first element inside soap:Body.
 */
@RestController
@RequestMapping("/mock/aquaco")
@ConditionalOnProperty(prefix = "paylink.mock.aquaco", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AquaCoMockController {

    static final MediaType XML_UTF8 = new MediaType("text", "xml", StandardCharsets.UTF_8);

    private final AquaCoMockService service;

    public AquaCoMockController(AquaCoMockService service) {
        this.service = service;
    }

    // The body is read as bytes so the XML parser can detect the encoding itself.
    @PostMapping(value = "/soap", consumes = {"text/xml", "application/xml"})
    public ResponseEntity<String> handle(@RequestBody byte[] body) {
        SoapRequest request = AquaCoXmlParser.parse(body);

        String responseXml = switch (request.operation()) {
            case "GetWaterBill" -> AquaCoXmlWriter.billResponse(
                    service.inquireBill(request.field("SubscriberNo")));
            case "PayWaterBill" -> AquaCoXmlWriter.paymentResponse(
                    service.payBill(request.field("SubscriberNo"), request.field("PaymentAmount"),
                            request.field("PaymentRef")));
            default -> throw new AquaCoMockException(AquaCoErrorCode.INVALID_XML,
                    "Unknown operation " + request.operation());
        };
        return ResponseEntity.ok().contentType(XML_UTF8).body(responseXml);
    }
}
