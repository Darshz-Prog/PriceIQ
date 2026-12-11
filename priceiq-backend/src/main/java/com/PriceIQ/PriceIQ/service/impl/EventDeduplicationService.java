package com.PriceIQ.PriceIQ.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class EventDeduplicationService {

    private static final String INSERT_SQL = """
            INSERT INTO processed_events (consumer_group, event_id)
            VALUES (?, ?)
            ON CONFLICT (consumer_group, event_id) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    /**
     * Atomically records (consumerGroup, eventId).
     * @return true if this is the first time this consumerGroup sees this eventId; false if duplicate.
     */
    public boolean markIfFirstTime(String consumerGroup, String eventId) {
        int rows = jdbcTemplate.update(INSERT_SQL, consumerGroup, eventId);
        return rows > 0;
    }

    /**
     * Resolves a deterministic eventId from header, payload key, or SHA-256 of payload.
     */
    public String resolveEventId(String headerEventId, String payloadIdempotencyKey, String rawPayload) {
        if (headerEventId != null && !headerEventId.isBlank()) {
            return headerEventId;
        }
        if (payloadIdempotencyKey != null && !payloadIdempotencyKey.isBlank()) {
            return payloadIdempotencyKey;
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawPayload.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            return String.valueOf(rawPayload.hashCode());
        }
    }
}
