package com.paylink.paylink.audit;

import com.paylink.paylink.common.web.CorrelationIdFilter;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Records audit trail entries for security, verification, account, and limit actions (NFR-5).
 */
@Service
public class AuditService {

	private final AuditLogRepository auditLogRepository;

	public AuditService(AuditLogRepository auditLogRepository) {
		this.auditLogRepository = auditLogRepository;
	}

	public void record(UUID actorUserId, String action, String entityType, String entityId, String details) {
		AuditLog entry = new AuditLog();
		entry.setActorUserId(actorUserId);
		entry.setAction(action);
		entry.setEntityType(entityType);
		entry.setEntityId(entityId);
		entry.setCorrelationId(CorrelationIdFilter.resolveOrGenerate(null));
		entry.setDetails(details);
		auditLogRepository.save(entry);
	}
}
