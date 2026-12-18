package com.paylink.paylink.billers.adapter;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** AquaCo SOAP/XML adapter. SOAP parsing is namespace-aware and disables external entities. */
@Component
public class AquaCoAdapter implements BillerAdapter {
    private static final String NS = "http://aquaco.example/water/v1";
    private final RestClient client;
    public AquaCoAdapter(@Value("${paylink.aquaco.base-url:http://localhost:8080/mock/aquaco}") String baseUrl,
                         @Value("${paylink.aquaco.timeout-ms:10000}") long timeoutMs) {
        client = AdapterHttp.client(baseUrl, timeoutMs);
    }
    @Override public String billerCode() { return "AQUACO"; }
    @Override public BillerBillInquiry inquire(String id) {
        Element op = send("GetWaterBill", "SubscriberNo", id);
        return new BillerBillInquiry(value(op,"SubscriberNo"), value(op,"SubscriberName"), decimal(op,"OutstandingAmount"), value(op,"CurrencyCode"), value(op,"BillingMonth"), null);
    }
    @Override public BillerPaymentResult submitPayment(BillerPaymentRequest r) {
        Element op = send("PayWaterBill", "SubscriberNo", r.customerIdentifier(), "PaymentAmount", r.amount().toPlainString(), "PaymentRef", r.reference());
        String code=value(op,"ResultCode");
        return new BillerPaymentResult("OK".equalsIgnoreCase(code) || "SUCCESS".equalsIgnoreCase(code) ? "PAID" : "FAILED", value(op,"AquaTxnId"), value(op,"PaymentRef"), r.customerIdentifier(), decimal(op,"PaidAmount"), "EGP", null);
    }
    @Override public BillerPaymentResult queryStatus(String ref) {
        throw new UnsupportedOperationException("AquaCo mock SOAP contract does not expose payment status lookup");
    }
    private Element send(String operation, String... fields) {
        StringBuilder body = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body><aq:").append(operation).append(" xmlns:aq=\"").append(NS).append("\">");
        for (int i=0;i<fields.length;i+=2) body.append("<aq:").append(fields[i]).append(">").append(escape(fields[i+1])).append("</aq:").append(fields[i]).append(">");
        body.append("</aq:").append(operation).append("></soap:Body></soap:Envelope>");
        try {
            String xml = client.post().uri("/soap").contentType(MediaType.parseMediaType("text/xml;charset=UTF-8")).body(body.toString()).retrieve().body(String.class);
            return result(operation, xml, secureFactory());
        } catch (ResourceAccessException e) { throw AdapterHttp.failure(billerCode(),e); }
        catch (org.springframework.web.client.RestClientResponseException e) { throw faultOrHttpFailure(operation,e); }
        catch (BillerIntegrationException e) { throw e; }
        catch (Exception e) { throw new BillerIntegrationException(billerCode(),"INVALID_SOAP_RESPONSE","Could not read AquaCo SOAP response",false,e); }
    }
    /** AquaCo sends SOAP faults with HTTP 500, so the reason has to be read from the error body. */
    private BillerIntegrationException faultOrHttpFailure(String operation, org.springframework.web.client.RestClientResponseException e) {
        try {
            result(operation, e.getResponseBodyAsString(), secureFactory());
        } catch (BillerIntegrationException fault) {
            return fault;
        } catch (Exception unreadable) {
            return AdapterHttp.httpFailure(billerCode(),e);
        }
        return AdapterHttp.httpFailure(billerCode(),e);
    }
    private static DocumentBuilderFactory secureFactory() throws javax.xml.parsers.ParserConfigurationException {
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance(); f.setNamespaceAware(true); f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true); f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true); f.setFeature("http://xml.org/sax/features/external-general-entities",false); f.setFeature("http://xml.org/sax/features/external-parameter-entities",false); f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,""); f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        return f;
    }
    private Element result(String operation, String xml, DocumentBuilderFactory f) throws Exception {
            Document d=f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            NodeListSearch search = new NodeListSearch(d.getDocumentElement());
            Element fault=search.first("Fault");
            if(fault!=null) {
                String code=value(fault,"ErrorCode"); String text=value(fault,"faultstring");
                throw new BillerIntegrationException(billerCode(), code==null?"SOAP_FAULT":code, text==null?fault.getTextContent().trim():text, false, null);
            }
            Element found=search.first(operation+"Response"); if(found==null) throw new IllegalStateException("AquaCo SOAP response is missing operation result"); return found;
    }
    private static String value(Element e,String name) { NodeListSearch s=new NodeListSearch(e); Element x=s.first(name); return x==null?null:x.getTextContent().trim(); }
    private static BigDecimal decimal(Element e,String name) { String v=value(e,name); return v==null?null:new BigDecimal(v); }
    private static String escape(String s) { return s==null?"":s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;"); }
    private static final class NodeListSearch { private final Element root; NodeListSearch(Element root){this.root=root;} Element first(String name){ return find(root,name); } private Element find(Element e,String n){ if(n.equals(e.getLocalName())) return e; for(Node c=e.getFirstChild();c!=null;c=c.getNextSibling()) if(c instanceof Element child){Element found=find(child,n);if(found!=null)return found;} return null;} }
}
