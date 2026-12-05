package org.teza.backend.cases;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateAnalysisRequest(
        @NotBlank @Size(max = 300) @Pattern(regexp = "[^\\x00]*") String title,
        @NotBlank @Size(max = 20000) @Pattern(regexp = "[^\\x00]*") String text,
        @NotNull SourceType sourceType,
        @NotBlank @Size(max = 1000) @Pattern(regexp = "[^\\x00]*") String preparationNote,
        @NotNull @AssertTrue Boolean preparedTextConfirmed) {
}
