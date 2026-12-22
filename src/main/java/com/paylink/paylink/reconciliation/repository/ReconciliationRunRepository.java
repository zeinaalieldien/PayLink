package com.paylink.paylink.reconciliation.repository;

import com.paylink.paylink.reconciliation.entity.ReconciliationRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRun, UUID> {

	Optional<ReconciliationRun> findByFileId(UUID fileId);

	List<ReconciliationRun> findAllByOrderByProcessedAtDesc();

	List<ReconciliationRun> findByBillerCodeIgnoreCaseOrderByProcessedAtDesc(String billerCode);
}
