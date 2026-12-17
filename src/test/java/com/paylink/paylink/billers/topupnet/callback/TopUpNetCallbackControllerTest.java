package com.paylink.paylink.billers.topupnet.callback;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** HTTP-level tests of the callback endpoint using a standalone MockMvc (no Spring Boot context, no database). */
class TopUpNetCallbackControllerTest {

    private static final String URL = "/api/billers/topupnet/callback";

    private final List<String> notifications = new ArrayList<>();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        notifications.clear();
        TopUpNetCallbackService service = new TopUpNetCallbackService(List.of(
                (reference, transactionId, status) -> notifications.add(reference + ":" + status)));
        service.registerPending("REF-1", "TUN-1", new BigDecimal("50.00"));
        mvc = MockMvcBuilders.standaloneSetup(new TopUpNetCallbackController(service))
                .setControllerAdvice(new TopUpNetCallbackExceptionHandler())
                .build();
    }

    private static String json(String transactionId, String reference, String status, String amount) {
        return "{\"transactionId\":\"" + transactionId + "\",\"reference\":\"" + reference
                + "\",\"status\":\"" + status + "\",\"phoneNumber\":\"01012345678\",\"amount\":" + amount
                + ",\"currency\":\"EGP\",\"completedAt\":\"2026-12-15T10:00:00Z\"}";
    }

    @Test
    void successCallback_returns200Processed() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json("TUN-1", "REF-1", "SUCCESS", "50.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("PROCESSED"))
                .andExpect(jsonPath("$.reference").value("REF-1"))
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void duplicateCallback_returns200DuplicateIgnored() throws Exception {
        String body = json("TUN-1", "REF-1", "SUCCESS", "50.00");
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("DUPLICATE_IGNORED"));

        org.assertj.core.api.Assertions.assertThat(notifications).hasSize(1);
    }

    @Test
    void conflictingCallback_returns409() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json("TUN-1", "REF-1", "SUCCESS", "50.00")));

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json("TUN-1", "REF-1", "FAILED", "50.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICTING_CALLBACK"));
    }

    @Test
    void unknownTransaction_returns404() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json("TUN-9", "NOPE", "SUCCESS", "50.00")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("UNKNOWN_TRANSACTION"));
    }

    @Test
    void invalidStatus_returns400() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json("TUN-1", "REF-1", "MAYBE", "50.00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_STATUS"));
    }

    @Test
    void missingFields_returns400() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SUCCESS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_CALLBACK_DATA"));
    }

    @Test
    void malformedJson_returns400() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST_BODY"));
    }

    @Test
    void missingBody_returns400() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_REQUEST_BODY"));
    }

    @Test
    void unexpectedError_returns500WithJsonBody_andDoesNotCrash() throws Exception {
        TopUpNetCallbackService broken = new TopUpNetCallbackService(List.of()) {
            @Override
            public TopUpNetCallbackDtos.CallbackResponse handleCallback(TopUpNetCallbackDtos.CallbackRequest request) {
                throw new IllegalStateException("boom");
            }
        };
        MockMvc brokenMvc = MockMvcBuilders.standaloneSetup(new TopUpNetCallbackController(broken))
                .setControllerAdvice(new TopUpNetCallbackExceptionHandler())
                .build();

        brokenMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json("TUN-1", "REF-1", "SUCCESS", "50.00")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorCode").value("UNEXPECTED_ERROR"));
    }
}
