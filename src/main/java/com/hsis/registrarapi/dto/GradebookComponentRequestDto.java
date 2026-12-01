package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record GradebookComponentRequestDto(
        @NotBlank(message = "Component name is required.")
        @Size(max = 100, message = "Component name must be 100 characters or fewer.")
        String name,

        @NotNull(message = "Weight percentage is required.")
        @DecimalMin(value = "1.0", message = "Weight must be at least 1%.")
        @DecimalMax(value = "100.0", message = "Weight cannot exceed 100%.")
        Double weightPercentage,

        @DecimalMin(value = "1.0", message = "Maximum score must be at least 1.")
        @DecimalMax(value = "1000.0", message = "Maximum score cannot exceed 1000.")
        Double maxScore,

        Integer displayOrder
) {}