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
 * Uploaded biller settlement CSV file preserved for idempotent reconciliation and auditability.
 */
@Entity
@Table(
		name = "settlement_files",
		uniqueConstraints = {
				@UniqueConstraint(name = "uk_settlement_files_biller_hash", columnNames = {"biller_code", "file_hash"})
		}
)
public class SettlementFile {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "file_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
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

	@Column(name = "raw_content", nullable = false, columnDefinition = "LONGTEXT")
	private String rawContent;

	@Column(name = "total_records", nullable = false)
	private int totalRecords = 0;

	@Column(name = "valid_records", nullable = false)
	private int validRecords = 0;

	@Column(name = "invalid_records", nullable = false)
	private int invalidRecords = 0;

	@Column(name = "duplicate_records", nullable = false)
	private int duplicateRecords = 0;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 30)
	private SettlementFileStatus status = SettlementFileStatus.UPLOADED;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "uploaded_by", length = 36, columnDefinition = "CHAR(36)")
	private UUID uploadedBy;

	@Column(name = "uploaded_at", nullable = false, updatable = false)
	private Instant uploadedAt;

	@PrePersist
	void prePersist() {
		if (uploadedAt == null) {
			uploadedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
		}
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

	public String getRawContent() {
		return rawContent;
	}

	public void setRawContent(String rawContent) {
		this.rawContent = rawContent;
	}

	public int getTotalRecords() {
		return totalRecords;
	}

	public void setTotalRecords(int totalRecords) {
		this.totalRecords = totalRecords;
	}

	public int getValidRecords() {
		return validRecords;
	}

	public void setValidRecords(int validRecords) {
		this.validRecords = validRecords;
	}

	public int getInvalidRecords() {
		return invalidRecords;
	}

	public void setInvalidRecords(int invalidRecords) {
		this.invalidRecords = invalidRecords;
	}

	public int getDuplicateRecords() {
		return duplicateRecords;
	}

	public void setDuplicateRecords(int duplicateRecords) {
		this.duplicateRecords = duplicateRecords;
	}

	public SettlementFileStatus getStatus() {
		return status;
	}

	public void setStatus(SettlementFileStatus status) {
		this.status = status;
	}

	public UUID getUploadedBy() {
		return uploadedBy;
	}

	public void setUploadedBy(UUID uploadedBy) {
		this.uploadedBy = uploadedBy;
	}

	public Instant getUploadedAt() {
		return uploadedAt;
	}

	public void setUploadedAt(Instant uploadedAt) {
		this.uploadedAt = uploadedAt;
	}
}
