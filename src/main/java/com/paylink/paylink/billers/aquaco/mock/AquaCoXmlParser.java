package com.paylink.paylink.billers.aquaco.mock;

import com.paylink.paylink.billers.aquaco.mock.AquaCoMockDtos.SoapRequest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * Reads an AquaCo SOAP request using the JDK's built-in XML parser (no extra dependency).
 * The parser is locked down: DOCTYPE, external entities and external DTDs are all refused (XXE protection).
 *
 * Expected shape:  Envelope / Body / [operation] / [field elements]
 */
public final class AquaCoXmlParser {

    public static final String SOAP_NS = "http://schemas.xmlsoap.org/soap/envelope/";
    public static final String AQUA_NS = "http://aquaco.example/water/v1";

    private AquaCoXmlParser() {
    }

    public static SoapRequest parse(byte[] xml) {
        if (xml == null || xml.length == 0) {
            throw invalid("Request body is empty");
        }

        Document document;
        try {
            document = newSecureBuilder().parse(new ByteArrayInputStream(xml));
        } catch (SAXException | IOException e) {
            // Deliberately generic: do not echo parser details back to the caller.
            throw invalid("Request is not well-formed XML");
        }

        Element envelope = document.getDocumentElement();
        if (!isElement(envelope, SOAP_NS, "Envelope")) {
            throw invalid("Root element must be soap:Envelope");
        }
        Element body = firstChildElement(envelope);
        if (body == null || !isElement(body, SOAP_NS, "Body")) {
            throw invalid("soap:Envelope must contain soap:Body");
        }
        Element operation = firstChildElement(body);
        if (operation == null || !AQUA_NS.equals(operation.getNamespaceURI())) {
            throw invalid("soap:Body must contain an AquaCo operation");
        }

        Map<String, String> fields = new HashMap<>();
        for (Node child = operation.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                fields.put(child.getLocalName(), child.getTextContent().trim());
            }
        }
        return new SoapRequest(operation.getLocalName(), fields);
    }

    private static DocumentBuilder newSecureBuilder() {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");

            DocumentBuilder builder = factory.newDocumentBuilder();
            // Without this the JDK prints "[Fatal Error]" to the console for every bad request.
            builder.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException e) {
                }

                @Override
                public void error(SAXParseException e) throws SAXException {
                    throw e;
                }

                @Override
                public void fatalError(SAXParseException e) throws SAXException {
                    throw e;
                }
            });
            return builder;
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("XML parser could not be configured safely", e);
        }
    }

    private static boolean isElement(Element element, String namespace, String localName) {
        return namespace.equals(element.getNamespaceURI()) && localName.equals(element.getLocalName());
    }

    private static Element firstChildElement(Element parent) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                return (Element) child;
            }
        }
        return null;
    }

    private static AquaCoMockException invalid(String message) {
        return new AquaCoMockException(AquaCoErrorCode.INVALID_XML, message);
    }
}
