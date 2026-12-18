package com.paylink.paylink.reconciliation.repository;

import com.paylink.paylink.reconciliation.entity.SettlementFile;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SettlementFileRepository extends JpaRepository<SettlementFile, UUID> {

	Optional<SettlementFile> findByBillerCodeIgnoreCaseAndFileHash(String billerCode, String fileHash);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT f FROM SettlementFile f WHERE f.fileId = :fileId")
	Optional<SettlementFile> findByIdForUpdate(@Param("fileId") UUID fileId);

	List<SettlementFile> findAllByOrderByUploadedAtDesc();
}
