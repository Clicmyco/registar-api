package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubmitOverridePetitionDto(
        @NotBlank(message = "Petition type is required (PREREQUISITE_WAIVER or CREDIT_OVERLOAD).")
        String petitionType,

        Long courseId,

        Long termId,

        Integer requestedMaxCredits,

        @NotBlank(message = "Please provide an academic justification for this override petition.")
        @Size(max = 600, message = "Justification must be 600 characters or fewer.")
        String studentJustification
) {}