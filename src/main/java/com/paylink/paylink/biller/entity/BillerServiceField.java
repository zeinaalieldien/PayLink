package com.paylink.paylink.biller.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

/**
 * Customer input field definition required for a biller service (FR-7).
 */
@Entity
@Table(
		name = "biller_service_fields",
		uniqueConstraints = @UniqueConstraint(name = "uk_biller_service_fields_key", columnNames = {"service_id", "field_key"})
)
public class BillerServiceField {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "field_id", nullable = false, updatable = false, length = 36, columnDefinition = "CHAR(36)")
	private UUID fieldId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "service_id", nullable = false)
	private BillerServiceOffering billerService;

	@Column(name = "field_key", nullable = false, length = 60)
	private String fieldKey;

	@Column(name = "label", nullable = false, length = 120)
	private String label;

	@Column(name = "field_type", nullable = false, length = 30)
	private String fieldType = "TEXT";

	@Column(name = "required", nullable = false)
	private boolean required = true;

	@Column(name = "validation_regex", length = 255)
	private String validationRegex;

	@Column(name = "display_order", nullable = false)
	private int displayOrder = 0;

	public UUID getFieldId() {
		return fieldId;
	}

	public void setFieldId(UUID fieldId) {
		this.fieldId = fieldId;
	}

	public BillerServiceOffering getBillerService() {
		return billerService;
	}

	public void setBillerService(BillerServiceOffering billerService) {
		this.billerService = billerService;
	}

	public String getFieldKey() {
		return fieldKey;
	}

	public void setFieldKey(String fieldKey) {
		this.fieldKey = fieldKey;
	}

	public String getLabel() {
		return label;
	}

	public void setLabel(String label) {
		this.label = label;
	}

	public String getFieldType() {
		return fieldType;
	}

	public void setFieldType(String fieldType) {
		this.fieldType = fieldType;
	}

	public boolean isRequired() {
		return required;
	}

	public void setRequired(boolean required) {
		this.required = required;
	}

	public String getValidationRegex() {
		return validationRegex;
	}

	public void setValidationRegex(String validationRegex) {
		this.validationRegex = validationRegex;
	}

	public int getDisplayOrder() {
		return displayOrder;
	}

	public void setDisplayOrder(int displayOrder) {
		this.displayOrder = displayOrder;
	}
}
