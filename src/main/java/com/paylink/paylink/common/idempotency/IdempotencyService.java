package com.paylink.paylink.common.idempotency;

import com.paylink.paylink.common.exception.IdempotencyConflictException;
import com.paylink.paylink.common.exception.InvalidOperationException;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Handles idempotency key hashing, conflict detection, and cached response replay.
 */
@Service
public class IdempotencyService {

	private final IdempotencyRecordRepository repository;
	private final ObjectMapper objectMapper;

	public IdempotencyService(IdempotencyRecordRepository repository, ObjectMapper objectMapper) {
		this.repository = repository;
		this.objectMapper = objectMapper;
	}

	public String hashRequest(String operation, UUID actorUserId, String canonicalPayload) {
		String raw = operation + "|" + actorUserId + "|" + canonicalPayload;
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(raw.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 unavailable", ex);
		}
	}

	public void requireValidKey(String idempotencyKey) {
		if (idempotencyKey == null || idempotencyKey.isBlank()) {
			throw new InvalidOperationException("Idempotency-Key header is required");
		}
	}

	public <T> Optional<T> findReplay(String idempotencyKey, String expectedHash, Class<T> responseType) {
		requireValidKey(idempotencyKey);
		Optional<IdempotencyRecord> existing = repository.findByKeyForUpdate(idempotencyKey.trim());
		if (existing.isEmpty()) {
			return Optional.empty();
		}
		IdempotencyRecord record = existing.get();
		if (!record.getRequestHash().equals(expectedHash)) {
			throw new IdempotencyConflictException("Idempotency-Key was already used with a different request payload");
		}
		try {
			return Optional.of(objectMapper.readValue(record.getResponseBody(), responseType));
		} catch (JacksonException ex) {
			throw new IllegalStateException("Failed to deserialize idempotency response", ex);
		}
	}

	public void saveResult(
			String idempotencyKey,
			UUID actorUserId,
			String operation,
			String requestHash,
			int httpStatus,
			Object response
	) {
		IdempotencyRecord record = new IdempotencyRecord();
		record.setIdempotencyKey(idempotencyKey.trim());
		record.setActorUserId(actorUserId);
		record.setOperation(operation);
		record.setRequestHash(requestHash);
		record.setHttpStatus(httpStatus);
		try {
			record.setResponseBody(objectMapper.writeValueAsString(response));
		} catch (JacksonException ex) {
			throw new IllegalStateException("Failed to serialize idempotency response", ex);
		}
		repository.saveAndFlush(record);
	}
}
