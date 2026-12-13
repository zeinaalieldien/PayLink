package com.paylink.paylink.pricing.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Admin-configurable promotion waiving service fees within an active time window.
 */
@Entity
@Table(name = "promotions")
public class Promotion {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "promotion_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID promotionId;

	@Column(name = "code", nullable = false, unique = true, length = 50)
	private String code;

	@Enumerated(EnumType.STRING)
	@Column(name = "service_category", length = 40)
	private ServiceCategory serviceCategory;

	@Column(name = "waive_fee", nullable = false)
	private boolean waiveFee = true;

	@Column(name = "auto_apply", nullable = false)
	private boolean autoApply = false;

	@Column(name = "valid_from", nullable = false)
	private Instant validFrom;

	@Column(name = "valid_to", nullable = false)
	private Instant validTo;

	@Column(name = "active", nullable = false)
	private boolean active = true;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@PrePersist
	@PreUpdate
	void touchUpdatedAt() {
		updatedAt = Instant.now();
	}

	public boolean isApplicableAt(Instant now, ServiceCategory targetCategory) {
		if (!active || !waiveFee) {
			return false;
		}
		if (now.isBefore(validFrom) || now.isAfter(validTo)) {
			return false;
		}
		return serviceCategory == null || serviceCategory == targetCategory;
	}

	public UUID getPromotionId() {
		return promotionId;
	}

	public void setPromotionId(UUID promotionId) {
		this.promotionId = promotionId;
	}

	public String getCode() {
		return code;
	}

	public void setCode(String code) {
		this.code = code;
	}

	public ServiceCategory getServiceCategory() {
		return serviceCategory;
	}

	public void setServiceCategory(ServiceCategory serviceCategory) {
		this.serviceCategory = serviceCategory;
	}

	public boolean isWaiveFee() {
		return waiveFee;
	}

	public void setWaiveFee(boolean waiveFee) {
		this.waiveFee = waiveFee;
	}

	public boolean isAutoApply() {
		return autoApply;
	}

	public void setAutoApply(boolean autoApply) {
		this.autoApply = autoApply;
	}

	public Instant getValidFrom() {
		return validFrom;
	}

	public void setValidFrom(Instant validFrom) {
		this.validFrom = validFrom;
	}

	public Instant getValidTo() {
		return validTo;
	}

	public void setValidTo(Instant validTo) {
		this.validTo = validTo;
	}

	public boolean isActive() {
		return active;
	}

	public void setActive(boolean active) {
		this.active = active;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public void setUpdatedAt(Instant updatedAt) {
		this.updatedAt = updatedAt;
	}
}
