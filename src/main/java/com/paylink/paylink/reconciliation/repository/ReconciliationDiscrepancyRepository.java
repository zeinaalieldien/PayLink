package com.paylink.paylink.reconciliation.repository;

import com.paylink.paylink.reconciliation.entity.DiscrepancyType;
import com.paylink.paylink.reconciliation.entity.ReconciliationDiscrepancy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ReconciliationDiscrepancyRepository extends JpaRepository<ReconciliationDiscrepancy, UUID> {

	List<ReconciliationDiscrepancy> findByReconciliationIdOrderByCreatedAtAsc(UUID reconciliationId);

	List<ReconciliationDiscrepancy> findByReconciliationIdAndDiscrepancyTypeOrderByCreatedAtAsc(
			UUID reconciliationId,
			DiscrepancyType discrepancyType
	);
}
