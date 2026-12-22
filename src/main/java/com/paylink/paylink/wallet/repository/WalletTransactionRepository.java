package com.paylink.paylink.wallet.repository;

import com.paylink.paylink.wallet.entity.WalletTransaction;
import com.paylink.paylink.wallet.entity.WalletTransactionType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, UUID> {

	List<WalletTransaction> findBySourceWallet_WalletIdOrTargetWallet_WalletIdOrderByCreatedAtDesc(
			UUID sourceWalletId,
			UUID targetWalletId
	);

	Optional<WalletTransaction> findFirstByTxTypeAndReferenceIdAndSourceWallet_WalletId(
			WalletTransactionType txType, //TRANSACTION SAVED BEFORE OR NOT
			String referenceId,
			UUID sourceWalletId
	);

	@Query("SELECT COALESCE(SUM(t.amount), 0) FROM WalletTransaction t "
			+ "WHERE t.txType = :txType AND t.referenceId = :referenceId")
	BigDecimal sumAmountByTxTypeAndReferenceId(
			@Param("txType") WalletTransactionType txType, //TOTAL AMOUNT OF MONEY FOR THE SAME TRANSACTION
			@Param("referenceId") String referenceId
	);
}
