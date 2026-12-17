package com.paylink.paylink.billers.aquaco.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * HTTP + XML level tests using a standalone MockMvc.
 * No Spring Boot context, no database, no Docker, and no real waiting (the delay is replaced by a no-op).
 */
class AquaCoMockControllerTest {

    private static final String URL = "/mock/aquaco/soap";
    private static final String AQ = "http://aquaco.example/water/v1";

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        AquaCoMockService service = new AquaCoMockService(() -> 3000L, ms -> { });
        mvc = MockMvcBuilders.standaloneSetup(new AquaCoMockController(service))
                .setControllerAdvice(new AquaCoMockExceptionHandler())
                .build();
    }

    // ---- request builders ----

    private static String soap(String operationXml) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body>"
                + operationXml + "</soap:Body></soap:Envelope>";
    }

    private static String inquiry(String subscriberNo) {
        return soap("<aq:GetWaterBill xmlns:aq=\"" + AQ + "\"><aq:SubscriberNo>" + subscriberNo
                + "</aq:SubscriberNo></aq:GetWaterBill>");
    }

    private static String payment(String subscriberNo, String amount, String ref) {
        return soap("<aq:PayWaterBill xmlns:aq=\"" + AQ + "\"><aq:SubscriberNo>" + subscriberNo
                + "</aq:SubscriberNo><aq:PaymentAmount>" + amount + "</aq:PaymentAmount><aq:PaymentRef>" + ref
                + "</aq:PaymentRef></aq:PayWaterBill>");
    }

    private MockHttpServletResponse send(String xml) throws Exception {
        return mvc.perform(post(URL).contentType("text/xml; charset=utf-8")
                .content(xml.getBytes(StandardCharsets.UTF_8))).andReturn().getResponse();
    }

    /** Reads the text of the first element with this AquaCo name from a response, or null if absent. */
    private static String valueOf(MockHttpServletResponse response, String elementName) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var document = factory.newDocumentBuilder().parse(
                new ByteArrayInputStream(response.getContentAsByteArray()));
        var nodes = document.getElementsByTagNameNS(AQ, elementName);
        return nodes.getLength() == 0 ? null : nodes.item(0).getTextContent();
    }

    private static void assertXmlContentType(MockHttpServletResponse response) {
        assertThat(response.getContentType()).startsWith("text/xml");
    }

    private void assertFault(MockHttpServletResponse response, String errorCode) throws Exception {
        assertThat(response.getStatus()).isEqualTo(500);
        assertXmlContentType(response);
        assertThat(valueOf(response, "ErrorCode")).isEqualTo(errorCode);
    }

    // ---- tests ----

    @Test
    void inquiry_valid_returnsBillXml() throws Exception {
        MockHttpServletResponse response = send(inquiry("5000000001"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertXmlContentType(response);
        assertThat(valueOf(response, "SubscriberName")).isEqualTo("Hoda Mahmoud");
        assertThat(valueOf(response, "OutstandingAmount")).isEqualTo("120.00");
        assertThat(valueOf(response, "CurrencyCode")).isEqualTo("EGP");
    }

    @Test
    void inquiry_unknownSubscriber_returnsFaultAq2001() throws Exception {
        assertFault(send(inquiry("5000000099")), "AQ-2001");
    }

    @Test
    void payment_valid_returnsConfirmationXml() throws Exception {
        MockHttpServletResponse response = send(payment("5000000001", "120.00", "PAY-1"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertXmlContentType(response);
        assertThat(valueOf(response, "ResultCode")).isEqualTo("OK");
        assertThat(valueOf(response, "AquaTxnId")).startsWith("AQ-");
        assertThat(valueOf(response, "PaymentRef")).isEqualTo("PAY-1");
        assertThat(valueOf(response, "PaidAmount")).isEqualTo("120.00");
    }

    @Test
    void payment_aboveBill_returnsFaultAq3002() throws Exception {
        assertFault(send(payment("5000000001", "120.01", "PAY-2")), "AQ-3002");
    }

    @Test
    void payment_invalidAmount_returnsFaultAq3001() throws Exception {
        assertFault(send(payment("5000000001", "-5", "PAY-3")), "AQ-3001");
        assertFault(send(payment("5000000001", "abc", "PAY-3")), "AQ-3001");
    }

    @Test
    void payment_missingField_returnsFaultAq1002() throws Exception {
        String noRef = soap("<aq:PayWaterBill xmlns:aq=\"" + AQ + "\"><aq:SubscriberNo>5000000001</aq:SubscriberNo>"
                + "<aq:PaymentAmount>10.00</aq:PaymentAmount></aq:PayWaterBill>");

        assertFault(send(noRef), "AQ-1002");
    }

    @Test
    void payment_refused_returnsFaultAq3003() throws Exception {
        assertFault(send(payment("5999999901", "10.00", "PAY-4")), "AQ-3003");
    }

    @Test
    void payment_internalErrorScenario_returnsServerFaultWithoutDetails() throws Exception {
        MockHttpServletResponse response = send(payment("5999999902", "10.00", "PAY-5"));

        assertFault(response, "AQ-9000");
        assertThat(response.getContentAsString()).contains("soap:Server").doesNotContain("Exception");
    }

    @Test
    void invalidXml_returnsFaultAq1001() throws Exception {
        assertFault(send("<soap:Envelope><oops>"), "AQ-1001");
    }

    @Test
    void unknownOperation_returnsFaultAq1001() throws Exception {
        assertFault(send(soap("<aq:DeleteEverything xmlns:aq=\"" + AQ + "\"/>")), "AQ-1001");
    }

    @Test
    void missingBody_returnsFaultAq1001() throws Exception {
        MockHttpServletResponse response = mvc.perform(post(URL).contentType("text/xml")).andReturn().getResponse();

        assertFault(response, "AQ-1001");
    }

    @Test
    void xxeAttempt_isRefusedWithoutLeakingFileContents() throws Exception {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE e [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + inquiry("&x;");

        MockHttpServletResponse response = send(xxe);

        assertFault(response, "AQ-1001");
        assertThat(response.getContentAsString()).doesNotContain("root:");
    }

    @Test
    void jsonContentType_isNotAccepted() throws Exception {
        int status = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(415);
    }
}
