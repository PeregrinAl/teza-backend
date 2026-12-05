package org.teza.backend.cases;

import java.time.Instant;
import java.util.UUID;

public record AnalysisSummaryResponse(UUID id, UUID questionId, String title,
        String status, SourceType sourceType, Instant createdAt) {
}
