package com.paylink.paylink.reconciliation.service;

import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.reconciliation.entity.SettlementRecordStatus;
import com.paylink.paylink.reconciliation.service.SettlementCsvParser.ParsedSettlementRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SettlementCsvParserTest {

	private SettlementCsvParser parser;

	@BeforeEach
	void setUp() {
		parser = new SettlementCsvParser("EGP", "Africa/Cairo");
	}

	@Test
	void parsesValidSettlementCsvAndHandlesHeaderOnlyEmptyFile() {
		String csv = """
				\uFEFFbiller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date
				ELC-1,PAY-1001,100.00,EGP,COMPLETED,2026-12-18T10:15:30Z
				ELC-2,PAY-1002,55.5,egp,FAILED,2026-12-18
				ELC-3,PAY-1003,20,EGP,PENDING,2026-12-18T12:00:00
				""";

		List<ParsedSettlementRow> rows = parser.parse(csv);
		assertThat(rows).hasSize(3);
		assertThat(rows).allSatisfy(r -> {
			assertThat(r.valid()).isTrue();
			assertThat(r.duplicateRecord()).isFalse();
		});
		assertThat(rows.get(0).amount()).isEqualByComparingTo("100.00");
		assertThat(rows.get(0).settlementStatus()).isEqualTo(SettlementRecordStatus.COMPLETED);
		assertThat(rows.get(1).settlementStatus()).isEqualTo(SettlementRecordStatus.FAILED);
		assertThat(rows.get(2).settlementStatus()).isEqualTo(SettlementRecordStatus.PENDING);

		String emptyHeaderOnly = "biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date\n";
		assertThat(parser.parse(emptyHeaderOnly)).isEmpty();
	}

	@Test
	void flagsInvalidFieldsAndDuplicateRowsSafelyWithoutAbortingValidRows() {
		String csv = """
				biller_transaction_ref,payment_reference,amount,currency,transaction_status,transaction_date
				ELC-1,PAY-1001,100.00,EGP,COMPLETED,2026-12-18T10:00:00Z
				ELC-1,PAY-1001,100.00,EGP,COMPLETED,2026-12-18T10:00:00Z
				,PAY-1003,-10.00,USD,BOGUS,not-a-date
				ELC-4,PAY-1004,10.00
				""";

		List<ParsedSettlementRow> rows = parser.parse(csv);
		assertThat(rows).hasSize(4);

		assertThat(rows.get(0).valid()).isTrue();
		assertThat(rows.get(0).duplicateRecord()).isFalse();

		assertThat(rows.get(1).valid()).isTrue();
		assertThat(rows.get(1).duplicateRecord()).isTrue();

		assertThat(rows.get(2).valid()).isFalse();
		assertThat(rows.get(2).validationError())
				.contains("biller_transaction_ref is required")
				.contains("amount must be greater than zero")
				.contains("unsupported currency")
				.contains("unsupported transaction_status")
				.contains("invalid transaction_date");

		assertThat(rows.get(3).valid()).isFalse();
		assertThat(rows.get(3).validationError()).contains("Expected 6 CSV columns");
	}

	@Test
	void rejectsBlankFileOrWrongHeader() {
		assertThatThrownBy(() -> parser.parse("   ")).isInstanceOf(InvalidOperationException.class);
		assertThatThrownBy(() -> parser.parse("wrong,header\n1,2")).isInstanceOf(InvalidOperationException.class);
	}
}
