package com.paylink.paylink.reconciliation.service;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.reconciliation.entity.SettlementRecordStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parses and validates biller settlement CSV files against the canonical 6-column schema:
 * {@code biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date}.
 */
@Component
public class SettlementCsvParser {

	public static final List<String> EXPECTED_HEADERS = List.of(
			"biller_transaction_ref",
			"payment_reference",
			"amount",
			"currency",
			"transaction_status",
			"transaction_date"
	);

	private final String expectedCurrency;
	private final ZoneId appZone;

	@Autowired
	public SettlementCsvParser(
			@Value("${paylink.app.currency:EGP}") String expectedCurrency,
			@Value("${paylink.app.timezone:Africa/Cairo}") String timezone
	) {
		this.expectedCurrency = expectedCurrency != null ? expectedCurrency.trim().toUpperCase(Locale.ROOT) : "EGP";
		this.appZone = ZoneId.of(timezone);
	}

	public record ParsedSettlementRow(
			int rowNumber,
			String billerTransactionRef,
			String paymentReference,
			BigDecimal amount,
			String currency,
			SettlementRecordStatus settlementStatus,
			Instant transactionDate,
			String rawLine,
			boolean valid,
			boolean duplicateRecord,
			String validationError
	) {
	}

	public List<ParsedSettlementRow> parse(String rawContent) {
		if (rawContent == null || rawContent.isBlank()) {
			throw new InvalidOperationException("Settlement CSV file is empty");
		}
		String content = stripBom(rawContent);
		List<String> lines = splitNonEmptyLines(content);
		if (lines.isEmpty()) {
			throw new InvalidOperationException("Settlement CSV file is empty");
		}

		List<String> headerCols = splitCsvLine(lines.getFirst()).stream()
				.map(h -> h.trim().toLowerCase(Locale.ROOT))
				.toList();
		if (!EXPECTED_HEADERS.equals(headerCols)) {
			throw new InvalidOperationException(
					"Invalid settlement CSV header. Expected: " + String.join(",", EXPECTED_HEADERS)
			);
		}

		List<ParsedSettlementRow> parsedRows = new ArrayList<>();
		Set<String> seenPaymentRefs = new HashSet<>();
		Set<String> seenBillerTxRefs = new HashSet<>();

		for (int i = 1; i < lines.size(); i++) {
			int rowNumber = i + 1;
			String rawLine = lines.get(i);
			parsedRows.add(parseDataRow(rowNumber, rawLine, seenPaymentRefs, seenBillerTxRefs));
		}
		return List.copyOf(parsedRows);
	}

	private ParsedSettlementRow parseDataRow(
			int rowNumber,
			String rawLine,
			Set<String> seenPaymentRefs,
			Set<String> seenBillerTxRefs
	) {
		String truncatedRaw = rawLine.length() <= 1000 ? rawLine : rawLine.substring(0, 1000);
		List<String> cols;
		try {
			cols = splitCsvLine(rawLine);
		} catch (IllegalArgumentException ex) {
			return invalidRow(rowNumber, null, null, null, null, null, null, truncatedRaw, ex.getMessage());
		}

		if (cols.size() != EXPECTED_HEADERS.size()) {
			return invalidRow(
					rowNumber, null, null, null, null, null, null, truncatedRaw,
					"Expected 6 CSV columns but found " + cols.size()
			);
		}

		String billerTxRef = trimToNull(cols.get(0));
		String paymentRef = trimToNull(cols.get(1));
		String amountRaw = trimToNull(cols.get(2));
		String currencyRaw = trimToNull(cols.get(3));
		String statusRaw = trimToNull(cols.get(4));
		String dateRaw = trimToNull(cols.get(5));

		List<String> errors = new ArrayList<>();
		if (billerTxRef == null) {
			errors.add("biller_transaction_ref is required");
		}
		if (paymentRef == null) {
			errors.add("payment_reference is required");
		}

		BigDecimal amount = null;
		if (amountRaw == null) {
			errors.add("amount is required");
		} else {
			try {
				amount = new BigDecimal(amountRaw).setScale(2, RoundingMode.HALF_UP);
				if (amount.compareTo(BigDecimal.ZERO) <= 0) {
					errors.add("amount must be greater than zero");
				}
			} catch (NumberFormatException ex) {
				errors.add("invalid amount '" + amountRaw + "'");
			}
		}

		String currency = currencyRaw != null ? currencyRaw.toUpperCase(Locale.ROOT) : null;
		if (currency == null) {
			errors.add("currency is required");
		} else if (!expectedCurrency.equals(currency)) {
			errors.add("unsupported currency '" + currency + "' (expected " + expectedCurrency + ")");
		}

		SettlementRecordStatus status = null;
		if (statusRaw == null) {
			errors.add("transaction_status is required");
		} else {
			status = parseStatus(statusRaw);
			if (status == null) {
				errors.add("unsupported transaction_status '" + statusRaw + "'");
			}
		}

		Instant txDate = null;
		if (dateRaw == null) {
			errors.add("transaction_date is required");
		} else {
			txDate = parseDate(dateRaw);
			if (txDate == null) {
				errors.add("invalid transaction_date '" + dateRaw + "'");
			}
		}

		if (!errors.isEmpty()) {
			return invalidRow(
					rowNumber, billerTxRef, paymentRef, amount, currency, status, txDate, truncatedRaw,
					String.join("; ", errors)
			);
		}

		boolean duplicateByPaymentRef = !seenPaymentRefs.add(paymentRef.toUpperCase(Locale.ROOT));
		boolean duplicateByBillerRef = !seenBillerTxRefs.add(billerTxRef.toUpperCase(Locale.ROOT));
		boolean isDuplicate = duplicateByPaymentRef || duplicateByBillerRef;

		return new ParsedSettlementRow(
				rowNumber,
				billerTxRef,
				paymentRef,
				amount,
				currency,
				status,
				txDate,
				truncatedRaw,
				true,
				isDuplicate,
				null
		);
	}

	private static ParsedSettlementRow invalidRow(
			int rowNumber,
			String billerTxRef,
			String paymentRef,
			BigDecimal amount,
			String currency,
			SettlementRecordStatus status,
			Instant txDate,
			String rawLine,
			String error
	) {
		return new ParsedSettlementRow(
				rowNumber,
				billerTxRef,
				paymentRef,
				amount,
				currency,
				status,
				txDate,
				rawLine,
				false,
				false,
				error.length() <= 500 ? error : error.substring(0, 500)
		);
	}

	private static SettlementRecordStatus parseStatus(String raw) {
		return switch (raw.trim().toUpperCase(Locale.ROOT)) {
			case "COMPLETED", "SUCCEEDED", "SUCCESS", "PAID", "SETTLED" -> SettlementRecordStatus.COMPLETED;
			case "FAILED", "FAIL", "REFUSED", "REJECTED" -> SettlementRecordStatus.FAILED;
			case "PENDING", "ACCEPTED", "UNKNOWN", "PROCESSING" -> SettlementRecordStatus.PENDING;
			default -> null;
		};
	}

	private Instant parseDate(String raw) {
		try {
			return Instant.parse(raw);
		} catch (DateTimeParseException ignored) {
			// Try next supported timestamp format
		}
		try {
			return LocalDateTime.parse(raw).atZone(appZone).toInstant();
		} catch (DateTimeParseException ignored) {
			// Try date-only ISO format next
		}
		try {
			return LocalDate.parse(raw).atStartOfDay(appZone).toInstant();
		} catch (DateTimeParseException ignored) {
			// Unrecognized date format handled by caller validation
		}
		return null;
	}

	private static List<String> splitNonEmptyLines(String content) {
		String[] rawLines = content.split("\\r?\\n");
		List<String> lines = new ArrayList<>();
		for (String line : rawLines) {
			if (!line.isBlank()) {
				lines.add(line);
			}
		}
		return lines;
	}

	static List<String> splitCsvLine(String line) {
		List<String> cols = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		boolean inQuotes = false;

		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (c == '"') {
				if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
					current.append('"');
					i++;
				} else {
					inQuotes = !inQuotes;
				}
			} else if (c == ',' && !inQuotes) {
				cols.add(current.toString());
				current.setLength(0);
			} else {
				current.append(c);
			}
		}
		if (inQuotes) {
			throw new IllegalArgumentException("Unclosed quote in CSV row");
		}
		cols.add(current.toString());
		return cols;
	}

	private static String stripBom(String content) {
		return content.startsWith("\uFEFF") ? content.substring(1) : content;
	}

	private static String trimToNull(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}
}
