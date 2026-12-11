package com.PriceIQ.PriceIQ.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRetentionJob {

    private static final int DELETE_BATCH_SIZE = 1000;

    private static final String DELETE_OUTBOX_SQL = """
            DELETE FROM outbox_events
            WHERE id IN (
                SELECT id FROM outbox_events
                WHERE status = 'PUBLISHED' AND published_at < ?
                ORDER BY id ASC
                LIMIT ?
            )
            """;

    private static final String DELETE_PROCESSED_SQL = """
            DELETE FROM processed_events
            WHERE id IN (
                SELECT id FROM processed_events
                WHERE processed_at < ?
                ORDER BY id ASC
                LIMIT ?
            )
            """;

    private final JdbcTemplate jdbcTemplate;

    @Value("${app.outbox.retention-days:7}")
    private int retentionDays = 7;

    @Scheduled(cron = "${app.outbox.cleanup-cron:0 0 3 * * *}")
    public void cleanupOldEvents() {
        Timestamp cutoff = Timestamp.valueOf(LocalDateTime.now().minusDays(Math.max(1, retentionDays)));
        int outboxDeleted = deleteInBatches(DELETE_OUTBOX_SQL, cutoff);
        int processedDeleted = deleteInBatches(DELETE_PROCESSED_SQL, cutoff);
        if (outboxDeleted > 0 || processedDeleted > 0) {
            log.info("Retention cleanup removed {} published outbox_events and {} processed_events older than {} days",
                    outboxDeleted, processedDeleted, retentionDays);
        }
    }

    private int deleteInBatches(String sql, Timestamp cutoff) {
        int total = 0;
        int deleted;
        do {
            deleted = jdbcTemplate.update(sql, cutoff, DELETE_BATCH_SIZE);
            total += deleted;
        } while (deleted == DELETE_BATCH_SIZE);
        return total;
    }
}
