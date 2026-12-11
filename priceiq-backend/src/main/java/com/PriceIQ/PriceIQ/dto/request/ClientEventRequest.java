package com.PriceIQ.PriceIQ.dto.request;

import com.PriceIQ.PriceIQ.entity.EventType;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientEventRequest {

    @NotNull
    private EventType eventType;

    @NotNull
    private Long productId;

    private String searchKeyword;

    private String sessionId;

    private String metadata;

    private String idempotencyKey;
}
