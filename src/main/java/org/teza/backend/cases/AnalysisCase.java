package org.teza.backend.cases;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "analysis_cases")
class AnalysisCase {
    @Id private UUID id;
    @Column(name = "question_id", nullable = false, updatable = false) private UUID questionId;
    @Column(nullable = false, length = 300, updatable = false) private String title;
    @Column(nullable = false, length = 20, updatable = false) private String status;
    @Column(name = "created_by", nullable = false, updatable = false) private String createdBy;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "source_id", updatable = false) private UUID sourceId;
    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", length = 20, updatable = false) private SourceType sourceType;
    @Column(name = "source_text", columnDefinition = "text", updatable = false) private String sourceText;
    @Column(name = "preparation_note", length = 1000, updatable = false) private String preparationNote;
    @Column(name = "source_version", updatable = false) private Integer sourceVersion;
    @Column(name = "source_expires_at", updatable = false) private Instant sourceExpiresAt;

    protected AnalysisCase() { }

    AnalysisCase(UUID questionId, CreateAnalysisRequest request, String editor) {
        id = UUID.randomUUID();
        this.questionId = questionId;
        title = request.title().strip();
        status = "draft";
        createdBy = editor;
        createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        sourceId = UUID.randomUUID();
        sourceType = request.sourceType();
        sourceText = request.text(); // Exact accepted text; never strip/normalize offsets.
        preparationNote = request.preparationNote().strip();
        sourceVersion = 1;
        sourceExpiresAt = createdAt.plus(30, ChronoUnit.DAYS);
    }

    AnalysisSummaryResponse summary() {
        return new AnalysisSummaryResponse(id, questionId, title, status, sourceType, createdAt);
    }

    AnalysisResponse response(Instant now) {
        if (sourceId == null) return new AnalysisResponse(id, questionId, title, status, createdBy, createdAt, null);
        boolean expired = !now.isBefore(sourceExpiresAt);
        return new AnalysisResponse(id, questionId, title, status, createdBy, createdAt,
                new AnalysisResponse.SourceDocumentResponse(sourceId, sourceType, sourceVersion,
                        preparationNote, expired ? null : sourceText, sourceExpiresAt, expired));
    }
}
