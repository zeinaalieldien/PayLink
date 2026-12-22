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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Individual reconciliation discrepancy flagged for Support/Admin review without mutating wallet balances.
 */
@Entity
@Table(name = "reconciliation_discrepancies")
public class ReconciliationDiscrepancy {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "discrepancy_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID discrepancyId;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "reconciliation_id", nullable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID reconciliationId;

	@Enumerated(EnumType.STRING)
	@Column(name = "discrepancy_type", nullable = false, length = 40)
	private DiscrepancyType discrepancyType;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "payment_id", length = 36, columnDefinition = "CHAR(36)")
	private UUID paymentId;

	@Column(name = "payment_reference", length = 100)
	private String paymentReference;

	@Column(name = "biller_transaction_ref", length = 120)
	private String billerTransactionRef;

	@Column(name = "expected_amount", precision = 19, scale = 2)
	private BigDecimal expectedAmount;

	@Column(name = "settled_amount", precision = 19, scale = 2)
	private BigDecimal settledAmount;

	@Column(name = "expected_status", length = 30)
	private String expectedStatus;

	@Column(name = "settled_status", length = 30)
	private String settledStatus;

	@Column(name = "currency", length = 10)
	private String currency;

	@Column(name = "details", nullable = false, length = 500)
	private String details;

	@Enumerated(EnumType.STRING)
	@Column(name = "resolution_status", nullable = false, length = 30)
	private DiscrepancyResolutionStatus resolutionStatus = DiscrepancyResolutionStatus.OPEN;

	@Column(name = "resolution_notes", length = 500)
	private String resolutionNotes;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "resolved_by", length = 36, columnDefinition = "CHAR(36)")
	private UUID resolvedBy;

	@Column(name = "resolved_at")
	private Instant resolvedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@PrePersist
	void prePersist() {
		if (createdAt == null) {
			createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
		}
		if (resolutionStatus == null) {
			resolutionStatus = DiscrepancyResolutionStatus.OPEN;
		}
	}

	public UUID getDiscrepancyId() {
		return discrepancyId;
	}

	public void setDiscrepancyId(UUID discrepancyId) {
		this.discrepancyId = discrepancyId;
	}

	public UUID getReconciliationId() {
		return reconciliationId;
	}

	public void setReconciliationId(UUID reconciliationId) {
		this.reconciliationId = reconciliationId;
	}

	public DiscrepancyType getDiscrepancyType() {
		return discrepancyType;
	}

	public void setDiscrepancyType(DiscrepancyType discrepancyType) {
		this.discrepancyType = discrepancyType;
	}

	public UUID getPaymentId() {
		return paymentId;
	}

	public void setPaymentId(UUID paymentId) {
		this.paymentId = paymentId;
	}

	public String getPaymentReference() {
		return paymentReference;
	}

	public void setPaymentReference(String paymentReference) {
		this.paymentReference = paymentReference;
	}

	public String getBillerTransactionRef() {
		return billerTransactionRef;
	}

	public void setBillerTransactionRef(String billerTransactionRef) {
		this.billerTransactionRef = billerTransactionRef;
	}

	public BigDecimal getExpectedAmount() {
		return expectedAmount;
	}

	public void setExpectedAmount(BigDecimal expectedAmount) {
		this.expectedAmount = expectedAmount;
	}

	public BigDecimal getSettledAmount() {
		return settledAmount;
	}

	public void setSettledAmount(BigDecimal settledAmount) {
		this.settledAmount = settledAmount;
	}

	public String getExpectedStatus() {
		return expectedStatus;
	}

	public void setExpectedStatus(String expectedStatus) {
		this.expectedStatus = expectedStatus;
	}

	public String getSettledStatus() {
		return settledStatus;
	}

	public void setSettledStatus(String settledStatus) {
		this.settledStatus = settledStatus;
	}

	public String getCurrency() {
		return currency;
	}

	public void setCurrency(String currency) {
		this.currency = currency;
	}

	public String getDetails() {
		return details;
	}

	public void setDetails(String details) {
		this.details = details;
	}

	public DiscrepancyResolutionStatus getResolutionStatus() {
		return resolutionStatus;
	}

	public void setResolutionStatus(DiscrepancyResolutionStatus resolutionStatus) {
		this.resolutionStatus = resolutionStatus;
	}

	public String getResolutionNotes() {
		return resolutionNotes;
	}

	public void setResolutionNotes(String resolutionNotes) {
		this.resolutionNotes = resolutionNotes;
	}

	public UUID getResolvedBy() {
		return resolvedBy;
	}

	public void setResolvedBy(UUID resolvedBy) {
		this.resolvedBy = resolvedBy;
	}

	public Instant getResolvedAt() {
		return resolvedAt;
	}

	public void setResolvedAt(Instant resolvedAt) {
		this.resolvedAt = resolvedAt;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public void setCreatedAt(Instant createdAt) {
		this.createdAt = createdAt;
	}
}
