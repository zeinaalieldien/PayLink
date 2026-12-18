package com.paylink.paylink.reconciliation.repository;

import com.paylink.paylink.reconciliation.entity.SettlementRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SettlementRecordRepository extends JpaRepository<SettlementRecord, UUID> {

	List<SettlementRecord> findByFileIdOrderByRowNumberAsc(UUID fileId);
}
