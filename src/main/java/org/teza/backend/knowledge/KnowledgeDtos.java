package org.teza.backend.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;

public final class KnowledgeDtos {
    private KnowledgeDtos() { }
    public record CatalogItem(@NotNull UUID id, @NotNull String title, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long argumentCount) { }
    public record MapSummary(@NotNull UUID id, @NotNull UUID questionId, @NotNull String questionTitle,
            @NotNull String title, @NotNull @Schema(allowableValues = {"private", "public"}) String visibility,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long version, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long argumentCount) { }
    public record ArgumentView(@NotNull UUID id, @NotNull String conclusion, @NotNull String premises,
            @NotNull String conditions, @NotNull @Schema(allowableValues = {"manual", "social", "ai"}) String origin) { }
    public record RelationView(@NotNull UUID id, @NotNull UUID fromId, @NotNull UUID toId,
            @NotNull @Schema(allowableValues = {"supports", "rebuts", "undercuts"}) String type) { }
    public record MapView(@NotNull UUID id, @NotNull UUID questionId, @NotNull String questionTitle,
            @NotNull String title, @NotNull @Schema(allowableValues = {"private", "public"}) String visibility,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long version, @NotNull List<ArgumentView> arguments, @NotNull List<RelationView> relations) { }
    // Deliberately excludes personal map IDs, owners, titles and working sources.
    public record PublicGraph(@NotNull UUID questionId, @NotNull String questionTitle,
            @NotNull List<ArgumentView> arguments, @NotNull List<RelationView> relations) { }
    public record CreateMap(@NotBlank @Size(max = 300) @Pattern(regexp = "[^\\x00]*") String questionTitle,
            UUID questionId) { }
    public record VisibilityChange(@NotNull @Min(0) Long version,
            @NotNull @Pattern(regexp = "private|public") String visibility) { }
    public record ArgumentChange(@NotNull @Min(0) Long version,
            @NotBlank @Size(max = 2000) @Pattern(regexp = "[^\\x00]*") String conclusion,
            @NotNull @Size(max = 8000) @Pattern(regexp = "[^\\x00]*") String premises,
            @NotNull @Size(max = 2000) @Pattern(regexp = "[^\\x00]*") String conditions) { }
    public record RelationChange(@NotNull @Min(0) Long version, @NotNull UUID fromId, @NotNull UUID toId,
            @NotNull @Pattern(regexp = "supports|rebuts|undercuts") String type) { }
}
