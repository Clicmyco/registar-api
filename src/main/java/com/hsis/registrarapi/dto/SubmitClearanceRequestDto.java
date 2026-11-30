package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SubmitClearanceRequestDto(
        @NotNull(message = "Hold ID is required.")
        Long holdId,

        @NotBlank(message = "Please explain how the hold requirement has been resolved.")
        @Size(max = 600, message = "Explanation must be 600 characters or fewer.")
        String studentStatement,

        @Size(max = 100, message = "Reference number must be 100 characters or fewer.")
        String referenceNumber
) {}