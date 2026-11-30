package com.vitryne.api.auth.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefreshRequestDTO(
        @Schema(description = "Refresh token recebido no login ou na última renovação")
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @NotBlank @Size(max = 200)
        String refreshToken
) {
    @Override
    public String toString() {
        return "RefreshRequestDTO[REDACTED]";
    }
}
