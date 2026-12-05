package org.teza.backend.cases;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

public enum SourceType {
    SYNTHETIC, PREPARED;

    @JsonValue
    public String value() { return name().toLowerCase(Locale.ROOT); }

    @JsonCreator
    public static SourceType fromValue(String value) {
        for (SourceType type : values()) if (type.value().equals(value)) return type;
        throw new IllegalArgumentException("Unknown source type");
    }
}
