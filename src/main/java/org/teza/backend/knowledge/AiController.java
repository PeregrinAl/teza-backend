package org.teza.backend.knowledge;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/knowledge")
class AiController {
    private final AiJobService jobs;
    private final SimilarityService similarity;
    AiController(AiJobService jobs,SimilarityService similarity) { this.jobs=jobs;this.similarity=similarity; }
    @PostMapping("/maps/{mapId}/ai-jobs")
    @ApiResponse(responseCode="202", description="Background job accepted", useReturnTypeSchema=true)
    ResponseEntity<AiDtos.Job> start(@PathVariable UUID mapId,@Valid @RequestBody AiDtos.Start input,Principal user) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(jobs.start(mapId,user.getName(),input));
    }
    @GetMapping("/maps/{mapId}/ai-jobs")
    ResponseEntity<List<AiDtos.Job>> latest(@PathVariable UUID mapId,Principal user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jobs.latest(mapId,user.getName()));
    }
    @GetMapping("/maps/{mapId}/ai-jobs/{jobId}")
    ResponseEntity<AiDtos.Job> job(@PathVariable UUID mapId,@PathVariable UUID jobId,Principal user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jobs.job(mapId,user.getName(),jobId));
    }
    @GetMapping("/public/arguments/{id}/similar") @SecurityRequirements
    ResponseEntity<List<AiDtos.Similar>> similar(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(similarity.similar(id));
    }
}
