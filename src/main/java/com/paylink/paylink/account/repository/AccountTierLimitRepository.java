package com.paylink.paylink.account.repository;

import com.paylink.paylink.account.entity.AccountTierLimit;
import com.paylink.paylink.account.entity.VerificationLevel;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountTierLimitRepository extends JpaRepository<AccountTierLimit, VerificationLevel> {
}
