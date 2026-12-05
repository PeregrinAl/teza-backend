package org.teza.backend.cases;

import java.time.Instant;
import java.util.UUID;

public record AnalysisResponse(UUID id, UUID questionId, String title, String status,
        String createdBy, Instant createdAt, SourceDocumentResponse source) {
    public record SourceDocumentResponse(UUID id, SourceType type, int version,
            String preparationNote, String text, Instant expiresAt, boolean expired) {
    }
}
