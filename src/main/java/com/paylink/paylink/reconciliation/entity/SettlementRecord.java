package com.paylink.paylink.reconciliation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Individual parsed row from a biller settlement CSV file, preserved with validation and duplicate flags.
 */
@Entity
@Table(
		name = "settlement_records",
		uniqueConstraints = {
				@UniqueConstraint(name = "uk_settlement_records_file_row", columnNames = {"file_id", "line_number"})
		}
)
public class SettlementRecord {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "record_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID recordId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "file_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID fileId;

	@Column(name = "line_number", nullable = false)
	private int rowNumber;

	@Column(name = "biller_transaction_ref", length = 120)
	private String billerTransactionRef;

	@Column(name = "payment_reference", length = 100)
	private String paymentReference;

	@Column(name = "amount", precision = 19, scale = 2)
	private BigDecimal amount;

	@Column(name = "currency", length = 10)
	private String currency;

	@Enumerated(EnumType.STRING)
	@Column(name = "settlement_status", length = 30)
	private SettlementRecordStatus settlementStatus;

	@Column(name = "transaction_date")
	private Instant transactionDate;

	@Column(name = "raw_line", nullable = false, length = 1000)
	private String rawLine;

	@Column(name = "valid", nullable = false)
	private boolean valid;

	@Column(name = "duplicate_record", nullable = false)
	private boolean duplicateRecord = false;

	@Column(name = "validation_error", length = 500)
	private String validationError;

	public UUID getRecordId() {
		return recordId;
	}

	public void setRecordId(UUID recordId) {
		this.recordId = recordId;
	}

	public UUID getFileId() {
		return fileId;
	}

	public void setFileId(UUID fileId) {
		this.fileId = fileId;
	}

	public int getRowNumber() {
		return rowNumber;
	}

	public void setRowNumber(int rowNumber) {
		this.rowNumber = rowNumber;
	}

	public String getBillerTransactionRef() {
		return billerTransactionRef;
	}

	public void setBillerTransactionRef(String billerTransactionRef) {
		this.billerTransactionRef = billerTransactionRef;
	}

	public String getPaymentReference() {
		return paymentReference;
	}

	public void setPaymentReference(String paymentReference) {
		this.paymentReference = paymentReference;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}

	public String getCurrency() {
		return currency;
	}

	public void setCurrency(String currency) {
		this.currency = currency;
	}

	public SettlementRecordStatus getSettlementStatus() {
		return settlementStatus;
	}

	public void setSettlementStatus(SettlementRecordStatus settlementStatus) {
		this.settlementStatus = settlementStatus;
	}

	public Instant getTransactionDate() {
		return transactionDate;
	}

	public void setTransactionDate(Instant transactionDate) {
		this.transactionDate = transactionDate;
	}

	public String getRawLine() {
		return rawLine;
	}

	public void setRawLine(String rawLine) {
		this.rawLine = rawLine;
	}

	public boolean isValid() {
		return valid;
	}

	public void setValid(boolean valid) {
		this.valid = valid;
	}

	public boolean isDuplicateRecord() {
		return duplicateRecord;
	}

	public void setDuplicateRecord(boolean duplicateRecord) {
		this.duplicateRecord = duplicateRecord;
	}

	public String getValidationError() {
		return validationError;
	}

	public void setValidationError(String validationError) {
		this.validationError = validationError;
	}
}
