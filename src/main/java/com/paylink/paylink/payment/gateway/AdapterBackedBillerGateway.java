package com.paylink.paylink.payment.gateway;

import com.paylink.paylink.billers.adapter.BillerAdapter;
import com.paylink.paylink.billers.adapter.BillerAdapterFactory;
import com.paylink.paylink.billers.adapter.BillerIntegrationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Bridges PayLink's Payment Processing domain to Person 3's {@link BillerAdapterFactory}.
 * Selects the adapter dynamically by biller code without ever injecting a single concrete {@link BillerAdapter}.
 */
@Service
public class AdapterBackedBillerGateway implements BillerIntegrationGateway {

	private static final Logger log = LoggerFactory.getLogger(AdapterBackedBillerGateway.class);

	private static final Set<String> STATUS_INQUIRY_ADAPTERS = Set.of(
			"ELECTROCO_V1",
			"ELECTROCO_V2",
			"TOPUPNET"
	);

	private static final Set<String> DEFINITIVE_FAILURE_CODES = Set.of(
			"PAYMENT_REFUSED",
			"TOPUP_REFUSED",
			"AQ-3003",
			"AQ-1001",
			"AQ-1002",
			"AQ-1003",
			"AQ-2001",
			"AQ-2002",
			"AQ-2003",
			"INVALID_METER_NUMBER",
			"INVALID_PHONE_NUMBER",
			"INVALID_REFERENCE",
			"INVALID_AMOUNT",
			"INVALID_FIELD",
			"METER_NOT_FOUND",
			"SUBSCRIBER_NOT_FOUND",
			"AMOUNT_EXCEEDS_BILL",
			"BILLER_HTTP_400",
			"BILLER_HTTP_422"
	);

	private final BillerAdapterFactory adapterFactory;
	private final String electroCoAdapterCode;
	private final String topUpNetCallbackUrl;

	public AdapterBackedBillerGateway(
			BillerAdapterFactory adapterFactory,
			@Value("${paylink.biller.electroco.adapter-code:ELECTROCO_V2}") String electroCoAdapterCode,
			@Value("${paylink.biller.topupnet.callback-url:http://localhost:8080/api/billers/topupnet/callback}") String topUpNetCallbackUrl
	) {
		this.adapterFactory = adapterFactory;
		this.electroCoAdapterCode = electroCoAdapterCode;
		this.topUpNetCallbackUrl = topUpNetCallbackUrl;
	}

	@Override
	public BillerPaymentResult submitPayment(BillerPaymentRequest request) {
		if (request == null || request.billerCode() == null || request.billerCode().isBlank()) {
			return BillerPaymentResult.failed(null, "Biller code is required");
		}
		String adapterCode = resolveAdapterCode(request.billerCode());
		BillerAdapter adapter;
		try {
			adapter = adapterFactory.forBiller(adapterCode);
		} catch (IllegalArgumentException ex) {
			log.error("No biller adapter registered for billerCode={} (resolved={})",
					request.billerCode(), adapterCode, ex);
			return BillerPaymentResult.timeoutOrUnknown(null, ex.getMessage());
		}

		String customerIdentifier = extractCustomerIdentifier(request.customerInputs());
		String callbackUrl = "TOPUPNET".equalsIgnoreCase(adapterCode) ? topUpNetCallbackUrl : null;

		try {
			com.paylink.paylink.billers.adapter.BillerPaymentResult adapterResult = adapter.submitPayment(
					new com.paylink.paylink.billers.adapter.BillerPaymentRequest(
							customerIdentifier,
							request.amount(),
							request.paymentReference(),
							callbackUrl
					)
			);
			return mapSubmissionResult(adapterCode, adapterResult);
		} catch (BillerIntegrationException ex) {
			return mapSubmissionException(adapterCode, ex);
		} catch (RuntimeException ex) {
			log.warn("Unexpected error during biller submission adapter={} ref={}: {}",
					adapterCode, request.paymentReference(), ex.getMessage(), ex);
			return BillerPaymentResult.timeoutOrUnknown(null, "Biller gateway error: " + ex.getMessage());
		}
	}

	@Override
	public BillerPaymentResult queryPaymentStatus(String paymentReference, String billerReference) {
		return BillerPaymentResult.timeoutOrUnknown(
				billerReference,
				"Biller code is required to select the adapter via BillerAdapterFactory"
		);
	}

	@Override
	public BillerPaymentResult queryPaymentStatus(String billerCode, String paymentReference, String billerReference) {
		if (billerCode == null || billerCode.isBlank()) {
			return queryPaymentStatus(paymentReference, billerReference);
		}
		if (getRetryCapability(billerCode) == RetryCapability.UNSUPPORTED) {
			log.info("Status inquiry not supported for billerCode={} ref={}; keeping UNKNOWN",
					billerCode, paymentReference);
			return BillerPaymentResult.timeoutOrUnknown(
					billerReference,
					"Status inquiry is not supported by biller " + billerCode
			);
		}

		String adapterCode = resolveAdapterCode(billerCode);
		try {
			BillerAdapter adapter = adapterFactory.forBiller(adapterCode);
			com.paylink.paylink.billers.adapter.BillerPaymentResult adapterResult =
					adapter.queryStatus(paymentReference);
			return mapStatusQueryResult(adapterCode, billerReference, adapterResult);
		} catch (UnsupportedOperationException ex) {
			log.warn("Adapter {} reported queryStatus unsupported for ref={}: {}",
					adapterCode, paymentReference, ex.getMessage());
			return BillerPaymentResult.timeoutOrUnknown(billerReference, ex.getMessage());
		} catch (BillerIntegrationException ex) {
			return mapQueryException(adapterCode, billerReference, ex);
		} catch (RuntimeException ex) {
			log.warn("Unexpected error querying status adapter={} ref={}: {}",
					adapterCode, paymentReference, ex.getMessage(), ex);
			return BillerPaymentResult.timeoutOrUnknown(billerReference, "Status inquiry error: " + ex.getMessage());
		}
	}

	@Override
	public RetryCapability getRetryCapability(String billerCode) {
		if (billerCode == null || billerCode.isBlank()) {
			return RetryCapability.UNSUPPORTED;
		}
		String adapterCode = resolveAdapterCode(billerCode);
		if (STATUS_INQUIRY_ADAPTERS.contains(adapterCode)) {
			return RetryCapability.STATUS_INQUIRY;
		}
		return RetryCapability.UNSUPPORTED;
	}

	String resolveAdapterCode(String billerCode) {
		String normalized = billerCode.trim().toUpperCase(Locale.ROOT);
		if ("ELECTROCO".equals(normalized)) {
			return electroCoAdapterCode.trim().toUpperCase(Locale.ROOT);
		}
		return normalized;
	}

	private BillerPaymentResult mapSubmissionResult(
			String adapterCode,
			com.paylink.paylink.billers.adapter.BillerPaymentResult res
	) {
		if (res == null || res.status() == null) {
			return BillerPaymentResult.timeoutOrUnknown(null, "Empty response from biller " + adapterCode);
		}
		String status = res.status().trim().toUpperCase(Locale.ROOT);
		return switch (status) {
			case "PAID", "SUCCESS", "SUCCEEDED", "COMPLETED" ->
					BillerPaymentResult.succeeded(res.transactionId(), "Biller confirmed payment (" + status + ")");
			case "FAILED", "REFUSED" ->
					BillerPaymentResult.failed(res.transactionId(), "Biller rejected payment (" + status + ")");
			case "ACCEPTED", "PENDING" ->
					BillerPaymentResult.timeoutOrUnknown(
							res.transactionId(),
							"Payment accepted asynchronously and still being processed (" + status + ")"
					);
			default ->
					BillerPaymentResult.timeoutOrUnknown(
							res.transactionId(),
							"Uncertain biller status (" + status + ")"
					);
		};
	}

	private BillerPaymentResult mapStatusQueryResult(
			String adapterCode,
			String existingBillerRef,
			com.paylink.paylink.billers.adapter.BillerPaymentResult res
	) {
		if (res == null || res.status() == null) {
			return BillerPaymentResult.timeoutOrUnknown(existingBillerRef, "Empty status query response from " + adapterCode);
		}
		String txId = (res.transactionId() != null && !res.transactionId().isBlank())
				? res.transactionId()
				: existingBillerRef;
		String status = res.status().trim().toUpperCase(Locale.ROOT);
		return switch (status) {
			case "PAID", "SUCCESS", "SUCCEEDED", "COMPLETED" ->
					BillerPaymentResult.succeeded(txId, "Status inquiry confirmed payment (" + status + ")");
			case "FAILED", "REFUSED" ->
					BillerPaymentResult.failed(txId, "Status inquiry confirmed failure (" + status + ")");
			case "ACCEPTED", "PENDING" ->
					BillerPaymentResult.timeoutOrUnknown(txId, "Payment still pending at biller (" + status + ")");
			default ->
					BillerPaymentResult.timeoutOrUnknown(txId, "Uncertain status from inquiry (" + status + ")");
		};
	}

	private BillerPaymentResult mapSubmissionException(String adapterCode, BillerIntegrationException ex) {
		String code = ex.getErrorCode() != null ? ex.getErrorCode().trim().toUpperCase(Locale.ROOT) : "";
		if (ex.isTimeout() || "BILLER_TIMEOUT".equals(code)) {
			log.warn("Biller timeout from adapter={}: {}", adapterCode, ex.getMessage());
			return BillerPaymentResult.timeoutOrUnknown(null, "Biller did not respond within timeout");
		}
		if (DEFINITIVE_FAILURE_CODES.contains(code)) {
			log.info("Definitive biller rejection adapter={} code={} message={}", adapterCode, code, ex.getMessage());
			return BillerPaymentResult.failed(null, code + ": " + ex.getMessage());
		}
		// 5xx outages, connection drops, or unreadable responses leave outcome uncertain -> UNKNOWN
		log.warn("Uncertain biller failure adapter={} code={} message={}", adapterCode, code, ex.getMessage());
		return BillerPaymentResult.timeoutOrUnknown(null, "Uncertain biller error (" + code + "): " + ex.getMessage());
	}

	private BillerPaymentResult mapQueryException(
			String adapterCode,
			String existingBillerRef,
			BillerIntegrationException ex
	) {
		String code = ex.getErrorCode() != null ? ex.getErrorCode().trim().toUpperCase(Locale.ROOT) : "";
		if (ex.isTimeout() || "BILLER_TIMEOUT".equals(code)
				|| "PAYMENT_NOT_FOUND".equals(code)
				|| "TOPUP_NOT_FOUND".equals(code)
				|| "BILLER_HTTP_404".equals(code)) {
			// A slow biller (e.g., 12s ElectroCo) may not yet have persisted the payment if queried early,
			// so 404 or timeout during status lookup MUST keep the payment UNKNOWN until retries settle.
			log.warn("Status inquiry inconclusive adapter={} code={} message={}", adapterCode, code, ex.getMessage());
			return BillerPaymentResult.timeoutOrUnknown(
					existingBillerRef,
					"Status inquiry inconclusive (" + code + "): " + ex.getMessage()
			);
		}
		log.warn("Status inquiry error adapter={} code={} message={}", adapterCode, code, ex.getMessage());
		return BillerPaymentResult.timeoutOrUnknown(
				existingBillerRef,
				"Status inquiry failed to confirm outcome (" + code + "): " + ex.getMessage()
		);
	}

	private static String extractCustomerIdentifier(Map<String, String> inputs) {
		if (inputs == null || inputs.isEmpty()) {
			return null;
		}
		for (String key : new String[]{"meterNumber", "subscriberNumber", "mobileNumber", "phoneNumber", "customerIdentifier"}) {
			String value = inputs.get(key);
			if (value != null && !value.isBlank()) {
				return value.trim();
			}
		}
		return inputs.values().stream()
				.filter(v -> v != null && !v.isBlank())
				.map(String::trim)
				.findFirst()
				.orElse(null);
	}
}
