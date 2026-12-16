package com.paylink.paylink.pricing.repository;

import com.paylink.paylink.pricing.entity.FeeRule;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface FeeRuleRepository extends JpaRepository<FeeRule, UUID> {

	Optional<FeeRule> findByServiceCategory(ServiceCategory serviceCategory);
}
