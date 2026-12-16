package com.paylink.paylink.wallet.repository;

import com.paylink.paylink.wallet.entity.Wallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface WalletRepository extends JpaRepository<Wallet, UUID> {

	Optional<Wallet> findByOwnerKey(String ownerKey);

	@Query("SELECT w.walletId FROM Wallet w WHERE w.ownerKey = :ownerKey")
	Optional<UUID> findWalletIdByOwnerKey(@Param("ownerKey") String ownerKey);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT w FROM Wallet w WHERE w.walletId = :walletId")
	Optional<Wallet> findByIdForUpdate(@Param("walletId") UUID walletId);
}
