package com.paylink.paylink.billers.electrocoV2.mock;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.billers.electroco.mock.ElectroCoMockService;
import com.paylink.paylink.billers.electrocoV2.v2.ElectroCoV2Signer;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** HTTP-level tests of the v2 mock (status codes, JSON field names, signature headers) using a standalone MockMvc. */
class ElectroCoV2MockControllerTest {

    private static final String BASE = "/mock/electroco/api/v2";

    private final ElectroCoV2Signer signer = new ElectroCoV2Signer("test-secret");
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ElectroCoV2MockService service = new ElectroCoV2MockService(new ElectroCoMockService(0),
                signer, 300, Clock.systemUTC());
        mvc = MockMvcBuilders.standaloneSetup(new ElectroCoV2MockController(service))
                .setControllerAdvice(new ElectroCoV2MockExceptionHandler())
                .build();
    }

    private String now() {
        return String.valueOf(Clock.systemUTC().instant().getEpochSecond());
    }

    @Test
    void inquiry_signed_returnsV2FieldNamesAndPiasters() throws Exception {
        String ts = now();
        mvc.perform(get(BASE + "/bills/10000001")
                        .header(ElectroCoV2Signer.TIMESTAMP_HEADER, ts)
                        .header(ElectroCoV2Signer.SIGNATURE_HEADER, signer.sign("GET", "/bills/10000001", ts, "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meterId").value("10000001"))
                .andExpect(jsonPath("$.subscriberName").value("Ahmed Hassan"))
                .andExpect(jsonPath("$.amountDuePiasters").value(35000))
                .andExpect(jsonPath("$.currencyCode").value("EGP"))
                .andExpect(jsonPath("$.period").value("2026-11"))
                .andExpect(jsonPath("$.dueOn").value("2026-12-31"));
    }

    @Test
    void payment_signed_returns200WithV2Fields() throws Exception {
        String ts = now();
        String payload = "meterId=10000001&amountPiasters=35000&merchantRef=V2-100";
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON)
                        .header(ElectroCoV2Signer.TIMESTAMP_HEADER, ts)
                        .header(ElectroCoV2Signer.SIGNATURE_HEADER, signer.sign("POST", "/payments", ts, payload))
                        .content("{\"meterId\":\"10000001\",\"amountPiasters\":35000,\"merchantRef\":\"V2-100\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("PAID"))
                .andExpect(jsonPath("$.merchantRef").value("V2-100"))
                .andExpect(jsonPath("$.electroTxnId").exists())
                .andExpect(jsonPath("$.amountPiasters").value(35000));
    }

    @Test
    void unsignedRequest_returns401WithV2ErrorBody() throws Exception {
        mvc.perform(get(BASE + "/bills/10000001"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("MISSING_SIGNATURE"))
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void badSignature_returns401() throws Exception {
        mvc.perform(get(BASE + "/bills/10000001")
                        .header(ElectroCoV2Signer.TIMESTAMP_HEADER, now())
                        .header(ElectroCoV2Signer.SIGNATURE_HEADER, "nope"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
    }

    @Test
    void malformedJson_returns400() throws Exception {
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"));
    }

    @Test
    void unknownMeter_signed_returns404() throws Exception {
        String ts = now();
        mvc.perform(get(BASE + "/bills/12345678")
                        .header(ElectroCoV2Signer.TIMESTAMP_HEADER, ts)
                        .header(ElectroCoV2Signer.SIGNATURE_HEADER, signer.sign("GET", "/bills/12345678", ts, "")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("METER_NOT_FOUND"));
    }
}
