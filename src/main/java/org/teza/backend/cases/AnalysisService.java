package org.teza.backend.cases;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
class AnalysisService {
    private final AnalysisRepository analyses;
    private final QuestionRepository questions;

    AnalysisService(AnalysisRepository analyses, QuestionRepository questions) {
        this.analyses = analyses;
        this.questions = questions;
    }

    @Transactional
    AnalysisResponse create(UUID questionId, CreateAnalysisRequest request, String editor) {
        requireQuestion(questionId, editor);
        return analyses.saveAndFlush(new AnalysisCase(questionId, request, editor)).response(Instant.now());
    }

    AnalysisPageResponse list(UUID questionId, String editor, int page, int size) {
        requireQuestion(questionId, editor);
        var result = analyses.findByQuestionIdAndCreatedBy(questionId, editor,
                PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))));
        return new AnalysisPageResponse(result.map(AnalysisCase::summary).getContent(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }

    AnalysisResponse get(UUID questionId, UUID id, String editor) {
        return analyses.findByIdAndQuestionIdAndCreatedBy(id, questionId, editor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Analysis not found"))
                .response(Instant.now());
    }

    @Scheduled(fixedDelay = 3600000, initialDelay = 3600000)
    @Transactional
    public void purgeExpiredText() { analyses.purgeExpiredText(Instant.now()); }

    private void requireQuestion(UUID id, String editor) {
        if (!questions.existsByIdAndCreatedBy(id, editor)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Question not found");
    }
}
