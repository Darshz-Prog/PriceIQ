package com.PriceIQ.PriceIQ.config;

import com.PriceIQ.PriceIQ.entity.OutboxStatus;
import com.PriceIQ.PriceIQ.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ObservabilityMetrics implements MeterBinder {

    private final OutboxEventRepository outboxEventRepository;

    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder("priceiq.outbox.events", outboxEventRepository,
                        repo -> repo.countByStatus(OutboxStatus.PENDING))
                .tag("status", "pending")
                .description("Number of outbox events awaiting Kafka delivery")
                .register(registry);

        Gauge.builder("priceiq.outbox.events", outboxEventRepository,
                        repo -> repo.countByStatus(OutboxStatus.PUBLISHED))
                .tag("status", "published")
                .description("Number of outbox events published to Kafka")
                .register(registry);

        Gauge.builder("priceiq.outbox.events", outboxEventRepository,
                        repo -> repo.countByStatus(OutboxStatus.FAILED))
                .tag("status", "failed")
                .description("Number of outbox events that exhausted retries")
                .register(registry);
    }
}
