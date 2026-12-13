package com.paylink.paylink.pricing.repository;

import com.paylink.paylink.pricing.entity.CommissionRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CommissionRuleRepository extends JpaRepository<CommissionRule, UUID> {

	Optional<CommissionRule> findByRuleCode(String ruleCode);
}
