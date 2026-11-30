package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReviewGraduationPetitionDto(
        // APPROVE, CONFER, or REJECT
        @NotBlank(message = "Decision action is required (APPROVE, CONFER, or REJECT).")
        String action,

        @Size(max = 400, message = "Reviewer note must be 400 characters or fewer.")
        String reviewerNote
) {}