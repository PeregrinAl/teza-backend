package org.teza.backend.cases;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface AnalysisRepository extends JpaRepository<AnalysisCase, UUID> {
    Page<AnalysisCase> findByQuestionIdAndCreatedBy(UUID questionId, String editor, Pageable page);
    Optional<AnalysisCase> findByIdAndQuestionIdAndCreatedBy(UUID id, UUID questionId, String editor);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AnalysisCase a set a.sourceText = null where a.sourceExpiresAt <= :now and a.sourceText is not null")
    int purgeExpiredText(Instant now);
}
