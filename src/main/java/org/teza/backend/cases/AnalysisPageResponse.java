package org.teza.backend.cases;

import java.util.List;

public record AnalysisPageResponse(List<AnalysisSummaryResponse> items, int page,
        int size, long totalElements, int totalPages) {
}
