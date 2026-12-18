package com.paylink.paylink.billers.electroco.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * HTTP-level tests (status codes and JSON shapes) using a standalone MockMvc.
 * No Spring Boot context and no database are started, so these run fast and independently.
 */
class ElectroCoMockControllerTest {

    private static final String BASE = "/mock/electroco/api/v1";

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ElectroCoMockService service = new ElectroCoMockService(12_000, ms -> { });
        mvc = MockMvcBuilders.standaloneSetup(new ElectroCoMockController(service))
                .setControllerAdvice(new ElectroCoMockExceptionHandler())
                .build();
    }

    private static String paymentJson(String meter, String amount, String reference) {
        return "{\"meterNumber\":\"" + meter + "\",\"amount\":" + amount + ",\"reference\":\"" + reference + "\"}";
    }

    @Test
    void inquiry_validMeter_returns200WithBill() throws Exception {
        mvc.perform(get(BASE + "/bills/10000001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meterNumber").value("10000001"))
                .andExpect(jsonPath("$.customerName").value("Ahmed Hassan"))
                .andExpect(jsonPath("$.amountDue").value(350.00))
                .andExpect(jsonPath("$.currency").value("EGP"));
    }

    @Test
    void inquiry_unknownMeter_returns404WithErrorBody() throws Exception {
        mvc.perform(get(BASE + "/bills/12345678"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("METER_NOT_FOUND"))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void payment_valid_returns200Paid() throws Exception {
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON)
                        .content(paymentJson("10000001", "350.00", "PAY-100")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.reference").value("PAY-100"))
                .andExpect(jsonPath("$.transactionId").exists())
                .andExpect(jsonPath("$.amount").value(350.00));
    }

    @Test
    void payment_invalidAmount_returns400() throws Exception {
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON)
                        .content(paymentJson("10000001", "-1", "PAY-101")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_AMOUNT"));
    }

    @Test
    void payment_malformedJson_returns400() throws Exception {
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST_BODY"));
    }

    @Test
    void payment_missingBody_returns400() throws Exception {
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST_BODY"));
    }

    @Test
    void scenario_serverErrorMeter_returns500() throws Exception {
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON)
                        .content(paymentJson("99999901", "10.00", "PAY-102")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"));
    }

    @Test
    void scenario_refusedMeter_returns422() throws Exception {
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON)
                        .content(paymentJson("99999903", "10.00", "PAY-103")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_REFUSED"));
    }

    @Test
    void payment_statusQuery_returnsRecordedPayment() throws Exception {
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson("10000003", "89.50", "PAY-104"))).andExpect(status().isOk());

        mvc.perform(get(BASE + "/payments/PAY-104"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));
        mvc.perform(get(BASE + "/payments/UNKNOWN-REF"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PAYMENT_NOT_FOUND"));
    }

    /**
     * Normal requests must finish well under the 1-second target. We only assert a loose
     * upper bound (after a warm-up call) because the mock has no artificial delay for normal meters;
     * the "never delayed" guarantee itself is proven deterministically in ElectroCoMockServiceTest.
     */
    @Test
    void normalRequests_completeWithinOneSecond() throws Exception {
        mvc.perform(get(BASE + "/bills/10000001")).andExpect(status().isOk()); // warm-up

        long start = System.nanoTime();
        mvc.perform(get(BASE + "/bills/10000002")).andExpect(status().isOk());
        mvc.perform(post(BASE + "/payments").contentType(MediaType.APPLICATION_JSON)
                .content(paymentJson("10000002", "100.00", "PAY-105"))).andExpect(status().isOk());
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(elapsed).isLessThan(Duration.ofSeconds(1));
    }
}
