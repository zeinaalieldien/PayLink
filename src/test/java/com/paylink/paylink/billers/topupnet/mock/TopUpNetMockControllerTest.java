package com.paylink.paylink.billers.topupnet.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.billers.topupnet.mock.TopUpNetMockDtos.CallbackPayload;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * HTTP-level tests (status codes and JSON shapes) using a standalone MockMvc.
 * No Spring Boot context, no database and no real callback are started, so these run fast and independently.
 */
class TopUpNetMockControllerTest {

    private static final String BASE = "/mock/topupnet/api/v1";
    private static final String CALLBACK_URL = "http://localhost:8080/api/billers/topupnet/callback";

    private final List<CallbackPayload> sentCallbacks = new ArrayList<>();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        sentCallbacks.clear();
        TopUpNetMockService service = new TopUpNetMockService(5_000, (task, delay) -> { },
                (url, payload) -> sentCallbacks.add(payload));
        mvc = MockMvcBuilders.standaloneSetup(new TopUpNetMockController(service))
                .setControllerAdvice(new TopUpNetMockExceptionHandler())
                .build();
    }

    private static String topUpJson(String phone, String amount, String reference) {
        return "{\"phoneNumber\":\"" + phone + "\",\"amount\":" + amount + ",\"reference\":\"" + reference
                + "\",\"callbackUrl\":\"" + CALLBACK_URL + "\"}";
    }

    @Test
    void topUp_valid_returns202Accepted() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON)
                        .content(topUpJson("01012345678", "50.00", "TOP-100")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.reference").value("TOP-100"))
                .andExpect(jsonPath("$.transactionId").exists())
                .andExpect(jsonPath("$.amount").value(50.00))
                .andExpect(jsonPath("$.currency").value("EGP"))
                .andExpect(jsonPath("$.operator").value("VODAFONE"));
    }

    @Test
    void topUp_invalidPhone_returns400() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON)
                        .content(topUpJson("123", "50.00", "TOP-101")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_PHONE_NUMBER"));
    }

    @Test
    void topUp_invalidAmount_returns400() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON)
                        .content(topUpJson("01012345678", "-1", "TOP-102")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_AMOUNT"));
    }

    @Test
    void topUp_missingRequiredFields_returns400() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_PHONE_NUMBER"));
    }

    @Test
    void topUp_malformedJson_returns400() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST_BODY"));
    }

    @Test
    void topUp_missingBody_returns400() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST_BODY"));
    }

    @Test
    void scenario_serverErrorPhone_returns500() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON)
                        .content(topUpJson("01099999901", "10.00", "TOP-103")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"));
    }

    @Test
    void scenario_refusedPhone_returns422() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON)
                        .content(topUpJson("01099999902", "10.00", "TOP-104")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("TOPUP_REFUSED"));
    }

    @Test
    void statusQuery_returnsAcceptedTopUp_andNotFoundForUnknown() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON)
                .content(topUpJson("01112345678", "25.50", "TOP-105"))).andExpect(status().isAccepted());

        mvc.perform(get(BASE + "/topups/TOP-105"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        mvc.perform(get(BASE + "/topups/UNKNOWN-REF"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("TOPUP_NOT_FOUND"));
    }

    @Test
    void triggerCallback_decidesTheTopUp_andSendsCallback() throws Exception {
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON)
                .content(topUpJson("01012345678", "50.00", "TOP-106"))).andExpect(status().isAccepted());

        mvc.perform(post(BASE + "/topups/TOP-106/callback"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        mvc.perform(get(BASE + "/topups/TOP-106"))
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        assertThat(sentCallbacks).hasSize(1);
        assertThat(sentCallbacks.get(0).reference()).isEqualTo("TOP-106");
    }

    @Test
    void triggerCallback_unknownReference_returns404() throws Exception {
        mvc.perform(post(BASE + "/topups/NOPE/callback"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("TOPUP_NOT_FOUND"));
    }

    /** The accept step must be fast because the slow part (the callback) happens later, off the request thread. */
    @Test
    void acceptRequests_completeWithinOneSecond() throws Exception {
        mvc.perform(get(BASE + "/topups/none")); // warm-up

        long start = System.nanoTime();
        mvc.perform(post(BASE + "/topups").contentType(MediaType.APPLICATION_JSON)
                .content(topUpJson("01012345678", "10.00", "TOP-107"))).andExpect(status().isAccepted());
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(elapsed).isLessThan(Duration.ofSeconds(1));
    }
}
