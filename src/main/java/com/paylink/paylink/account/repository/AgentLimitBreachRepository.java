package com.paylink.paylink.account.repository;

import com.paylink.paylink.account.entity.AgentLimitBreach;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AgentLimitBreachRepository extends JpaRepository<AgentLimitBreach, UUID> {

	List<AgentLimitBreach> findByAgent_UserIdOrderByCreatedAtDesc(UUID agentUserId);
}
