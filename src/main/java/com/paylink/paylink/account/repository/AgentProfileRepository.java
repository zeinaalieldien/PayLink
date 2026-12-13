package com.paylink.paylink.account.repository;

import com.paylink.paylink.account.entity.AgentProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AgentProfileRepository extends JpaRepository<AgentProfile, UUID> {
}
