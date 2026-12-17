package com.paylink.paylink.billers.aquaco.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.billers.aquaco.mock.AquaCoMockDtos.SoapRequest;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class AquaCoXmlParserTest {

    private static final String SOAP = "http://schemas.xmlsoap.org/soap/envelope/";
    private static final String AQ = "http://aquaco.example/water/v1";

    private static byte[] bytes(String xml) {
        return xml.getBytes(StandardCharsets.UTF_8);
    }

    private static String envelope(String bodyContent) {
        return "<soap:Envelope xmlns:soap=\"" + SOAP + "\"><soap:Body>" + bodyContent + "</soap:Body></soap:Envelope>";
    }

    private void assertInvalidXml(String xml) {
        assertThatThrownBy(() -> AquaCoXmlParser.parse(bytes(xml)))
                .isInstanceOfSatisfying(AquaCoMockException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(AquaCoErrorCode.INVALID_XML));
    }

    @Test
    void parse_inquiry_readsOperationAndFields() {
        SoapRequest request = AquaCoXmlParser.parse(bytes(envelope(
                "<aq:GetWaterBill xmlns:aq=\"" + AQ + "\"><aq:SubscriberNo> 5000000001 </aq:SubscriberNo></aq:GetWaterBill>")));

        assertThat(request.operation()).isEqualTo("GetWaterBill");
        assertThat(request.field("SubscriberNo")).isEqualTo("5000000001"); // trimmed
    }

    @Test
    void parse_payment_readsAllFields() {
        SoapRequest request = AquaCoXmlParser.parse(bytes(envelope(
                "<aq:PayWaterBill xmlns:aq=\"" + AQ + "\"><aq:SubscriberNo>5000000001</aq:SubscriberNo>"
                        + "<aq:PaymentAmount>120.00</aq:PaymentAmount><aq:PaymentRef>PAY-1</aq:PaymentRef></aq:PayWaterBill>")));

        assertThat(request.operation()).isEqualTo("PayWaterBill");
        assertThat(request.field("PaymentAmount")).isEqualTo("120.00");
        assertThat(request.field("PaymentRef")).isEqualTo("PAY-1");
        assertThat(request.field("Missing")).isNull();
    }

    @Test
    void parse_emptyBody_isInvalidXml() {
        assertThatThrownBy(() -> AquaCoXmlParser.parse(new byte[0]))
                .isInstanceOfSatisfying(AquaCoMockException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(AquaCoErrorCode.INVALID_XML));
    }

    @Test
    void parse_malformedXml_isInvalidXml() {
        assertInvalidXml("<soap:Envelope><unclosed>");
        assertInvalidXml("this is not xml");
    }

    @Test
    void parse_wrongStructure_isInvalidXml() {
        assertInvalidXml("<Envelope/>");                                             // no SOAP namespace
        assertInvalidXml("<soap:Envelope xmlns:soap=\"" + SOAP + "\"/>");             // no Body
        assertInvalidXml(envelope(""));                                               // no operation
        assertInvalidXml(envelope("<x:GetWaterBill xmlns:x=\"urn:other\"/>"));        // wrong namespace
    }

    @Test
    void parse_doctypeWithExternalEntity_isRefused() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE e [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + envelope("<aq:GetWaterBill xmlns:aq=\"" + AQ + "\"><aq:SubscriberNo>&x;</aq:SubscriberNo></aq:GetWaterBill>");

        assertInvalidXml(xxe);
    }
}
