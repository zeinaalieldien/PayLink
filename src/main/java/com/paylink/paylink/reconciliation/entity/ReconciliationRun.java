package com.paylink.paylink.reconciliation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Persisted reconciliation summary report generated for a settlement file (FR-23).
 */
@Entity
@Table(
		name = "reconciliation_runs",
		uniqueConstraints = {
				@UniqueConstraint(name = "uk_reconciliation_file", columnNames = {"file_id"})
		}
)
public class ReconciliationRun {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "reconciliation_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID reconciliationId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "file_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID fileId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "biller_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID billerId;

	@Column(name = "biller_code", nullable = false, length = 50)
	private String billerCode;

	@Column(name = "file_name", nullable = false, length = 255)
	private String fileName;

	@Column(name = "file_hash", nullable = false, length = 64, columnDefinition = "CHAR(64)")
	private String fileHash;

	@Column(name = "settlement_date")
	private LocalDate settlementDate;

	@Column(name = "processed_at", nullable = false, updatable = false)
	private Instant processedAt;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "triggered_by", length = 36, columnDefinition = "CHAR(36)")
	private UUID triggeredBy;

	@Column(name = "total_settlement_records", nullable = false)
	private int totalSettlementRecords = 0;

	@Column(name = "matched_count", nullable = false)
	private int matchedCount = 0;

	@Column(name = "missing_paylink_count", nullable = false)
	private int missingPaylinkCount = 0;

	@Column(name = "missing_settlement_count", nullable = false)
	private int missingSettlementCount = 0;

	@Column(name = "amount_mismatch_count", nullable = false)
	private int amountMismatchCount = 0;

	@Column(name = "status_mismatch_count", nullable = false)
	private int statusMismatchCount = 0;

	@Column(name = "duplicate_record_count", nullable = false)
	private int duplicateRecordCount = 0;

	@Column(name = "invalid_record_count", nullable = false)
	private int invalidRecordCount = 0;

	@Enumerated(EnumType.STRING)
	@Column(name = "overall_status", nullable = false, length = 30)
	private ReconciliationStatus overallStatus;

	@PrePersist
	void prePersist() {
		if (processedAt == null) {
			processedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
		}
	}

	public UUID getReconciliationId() {
		return reconciliationId;
	}

	public void setReconciliationId(UUID reconciliationId) {
		this.reconciliationId = reconciliationId;
	}

	public UUID getFileId() {
		return fileId;
	}

	public void setFileId(UUID fileId) {
		this.fileId = fileId;
	}

	public UUID getBillerId() {
		return billerId;
	}

	public void setBillerId(UUID billerId) {
		this.billerId = billerId;
	}

	public String getBillerCode() {
		return billerCode;
	}

	public void setBillerCode(String billerCode) {
		this.billerCode = billerCode;
	}

	public String getFileName() {
		return fileName;
	}

	public void setFileName(String fileName) {
		this.fileName = fileName;
	}

	public String getFileHash() {
		return fileHash;
	}

	public void setFileHash(String fileHash) {
		this.fileHash = fileHash;
	}

	public LocalDate getSettlementDate() {
		return settlementDate;
	}

	public void setSettlementDate(LocalDate settlementDate) {
		this.settlementDate = settlementDate;
	}

	public Instant getProcessedAt() {
		return processedAt;
	}

	public void setProcessedAt(Instant processedAt) {
		this.processedAt = processedAt;
	}

	public UUID getTriggeredBy() {
		return triggeredBy;
	}

	public void setTriggeredBy(UUID triggeredBy) {
		this.triggeredBy = triggeredBy;
	}

	public int getTotalSettlementRecords() {
		return totalSettlementRecords;
	}

	public void setTotalSettlementRecords(int totalSettlementRecords) {
		this.totalSettlementRecords = totalSettlementRecords;
	}

	public int getMatchedCount() {
		return matchedCount;
	}

	public void setMatchedCount(int matchedCount) {
		this.matchedCount = matchedCount;
	}

	public int getMissingPaylinkCount() {
		return missingPaylinkCount;
	}

	public void setMissingPaylinkCount(int missingPaylinkCount) {
		this.missingPaylinkCount = missingPaylinkCount;
	}

	public int getMissingSettlementCount() {
		return missingSettlementCount;
	}

	public void setMissingSettlementCount(int missingSettlementCount) {
		this.missingSettlementCount = missingSettlementCount;
	}

	public int getAmountMismatchCount() {
		return amountMismatchCount;
	}

	public void setAmountMismatchCount(int amountMismatchCount) {
		this.amountMismatchCount = amountMismatchCount;
	}

	public int getStatusMismatchCount() {
		return statusMismatchCount;
	}

	public void setStatusMismatchCount(int statusMismatchCount) {
		this.statusMismatchCount = statusMismatchCount;
	}

	public int getDuplicateRecordCount() {
		return duplicateRecordCount;
	}

	public void setDuplicateRecordCount(int duplicateRecordCount) {
		this.duplicateRecordCount = duplicateRecordCount;
	}

	public int getInvalidRecordCount() {
		return invalidRecordCount;
	}

	public void setInvalidRecordCount(int invalidRecordCount) {
		this.invalidRecordCount = invalidRecordCount;
	}

	public ReconciliationStatus getOverallStatus() {
		return overallStatus;
	}

	public void setOverallStatus(ReconciliationStatus overallStatus) {
		this.overallStatus = overallStatus;
	}
}
