package org.teza.backend.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
import org.teza.backend.cases.SourceType;

public final class AiDtos {
    private AiDtos() { }
    public record Start(@NotNull @Min(0) Long version,
            @NotNull @Pattern(regexp="generate|extract|embeddings") String operation,
            @Size(max=20000) @Pattern(regexp="[^\\x00]*") String text,
            SourceType sourceType, @Size(max=1000) @Pattern(regexp="[^\\x00]*") String preparationNote,
            Boolean preparedTextConfirmed) { }
    public record Job(@NotNull UUID id, @NotNull UUID mapId, @NotNull String operation,
            @NotNull String status, @NotNull String message, @NotNull String model,
            @NotNull String embeddingModel) { }
    public record ProposedArgument(@NotBlank @Size(max=2000) @Pattern(regexp="[^\\x00]*") String conclusion,
            @NotNull @Size(max=8000) @Pattern(regexp="[^\\x00]*") String premises,
            @NotNull @Size(max=2000) @Pattern(regexp="[^\\x00]*") String conditions) { }
    public record ProposedRelation(@Min(0) int from, @Min(0) int to,
            @NotNull @Pattern(regexp="supports|rebuts|undercuts") String type) { }
    public record Proposal(@NotNull @Size(max=6) List<@jakarta.validation.Valid ProposedArgument> arguments,
            @NotNull @Size(max=12) List<@jakarta.validation.Valid ProposedRelation> relations) { }
    public record Similar(@NotNull UUID argumentId, @NotNull String conclusion, @NotNull UUID questionId,
            @NotNull String questionTitle, @NotNull String model,
            @Schema(requiredMode=Schema.RequiredMode.REQUIRED, description="Cosine content similarity, not truth probability") double score,
            @NotNull String type) { }
}
