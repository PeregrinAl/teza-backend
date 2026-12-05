package org.teza.backend.cases;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/questions/{questionId}/analyses")
class AnalysisController {
    private final AnalysisService analyses;

    AnalysisController(AnalysisService analyses) { this.analyses = analyses; }

    @PostMapping
    @ApiResponse(responseCode = "201", description = "Private draft created", useReturnTypeSchema = true)
    ResponseEntity<AnalysisResponse> create(@PathVariable UUID questionId,
            @Valid @RequestBody CreateAnalysisRequest request, Principal editor) {
        var result = analyses.create(questionId, request, editor.getName());
        return ResponseEntity.created(URI.create("/api/v1/questions/" + questionId + "/analyses/" + result.id())).body(result);
    }

    @GetMapping
    AnalysisPageResponse list(@PathVariable UUID questionId, Principal editor,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return analyses.list(questionId, editor.getName(), page, size);
    }

    @GetMapping("/{id}")
    AnalysisResponse get(@PathVariable UUID questionId, @PathVariable UUID id, Principal editor) {
        return analyses.get(questionId, id, editor.getName());
    }
}
