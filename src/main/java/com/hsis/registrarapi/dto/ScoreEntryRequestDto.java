package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ScoreEntryRequestDto(
        @NotNull(message = "Enrollment ID is required.")
        Long enrollmentId,

        @NotNull(message = "Component ID is required.")
        Long componentId,

        @DecimalMin(value = "0.0", message = "Score cannot be negative.")
        Double pointsEarned,

        @Size(max = 300, message = "Feedback must be 300 characters or fewer.")
        String feedback
) {}