package com.paylink.paylink.pricing.repository;

import com.paylink.paylink.pricing.entity.AgentCommission;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentCommissionRepository extends JpaRepository<AgentCommission, UUID> {

	Optional<AgentCommission> findByReferenceId(String referenceId);

	List<AgentCommission> findByAgentUserIdOrderByCreatedAtDesc(UUID agentUserId);
}
