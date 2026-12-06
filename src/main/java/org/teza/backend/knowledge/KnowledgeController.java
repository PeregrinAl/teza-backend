package org.teza.backend.knowledge;

import static org.teza.backend.knowledge.KnowledgeDtos.*;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/knowledge")
class KnowledgeController {
    private final KnowledgeService service;
    KnowledgeController(KnowledgeService service) { this.service = service; }
    @GetMapping("/public/questions") @SecurityRequirements
    ResponseEntity<List<CatalogItem>> catalog(@RequestParam(defaultValue = "") @Size(max = 300) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page) {
        return noCache(service.catalog(q.strip(), page));
    }
    @GetMapping("/public/questions/{id}") @SecurityRequirements
    ResponseEntity<PublicGraph> graph(@PathVariable UUID id) { return noCache(service.graph(id)); }
    @GetMapping("/maps")
    ResponseEntity<List<MapSummary>> mine(Principal user, @RequestParam(defaultValue = "0") @Min(0) int page) {
        return noCache(service.mine(user.getName(), page));
    }
    @GetMapping("/maps/{id}")
    ResponseEntity<MapView> map(@PathVariable UUID id, Principal user) { return noCache(service.map(id, user.getName())); }
    @PostMapping("/maps")
    @ApiResponse(responseCode = "201", description = "Private map created", useReturnTypeSchema = true)
    ResponseEntity<MapView> create(@Valid @RequestBody CreateMap input, Principal user) {
        var result = service.create(input, user.getName());
        return ResponseEntity.created(URI.create("/api/v1/knowledge/maps/" + result.id())).cacheControl(CacheControl.noStore()).body(result);
    }
    @PatchMapping("/maps/{id}/visibility")
    MapView visibility(@PathVariable UUID id, @Valid @RequestBody VisibilityChange input, Principal user) {
        return service.visibility(id, user.getName(), input);
    }
    @PostMapping("/maps/{id}/arguments")
    MapView addArgument(@PathVariable UUID id, @Valid @RequestBody ArgumentChange input, Principal user) {
        return service.saveArgument(id, user.getName(), null, input);
    }
    @PatchMapping("/maps/{id}/arguments/{argumentId}")
    MapView editArgument(@PathVariable UUID id, @PathVariable UUID argumentId,
            @Valid @RequestBody ArgumentChange input, Principal user) {
        return service.saveArgument(id, user.getName(), argumentId, input);
    }
    @DeleteMapping("/maps/{id}/arguments/{argumentId}")
    MapView deleteArgument(@PathVariable UUID id, @PathVariable UUID argumentId,
            @RequestParam @Min(0) long version, Principal user) {
        return service.deleteArgument(id, user.getName(), argumentId, version);
    }
    @PostMapping("/maps/{id}/relations")
    MapView addRelation(@PathVariable UUID id, @Valid @RequestBody RelationChange input, Principal user) {
        return service.addRelation(id, user.getName(), input);
    }
    @DeleteMapping("/maps/{id}/relations/{relationId}")
    MapView deleteRelation(@PathVariable UUID id, @PathVariable UUID relationId,
            @RequestParam @Min(0) long version, Principal user) {
        return service.deleteRelation(id, user.getName(), relationId, version);
    }
    private static <T> ResponseEntity<T> noCache(T result) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result); }
}
