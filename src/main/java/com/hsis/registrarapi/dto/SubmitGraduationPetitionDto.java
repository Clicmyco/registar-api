package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubmitGraduationPetitionDto(
        @Size(max = 30, message = "Program code must be 30 characters or fewer.")
        String programCode,

        @NotBlank(message = "Please enter your full legal name as it should appear on your diploma.")
        @Size(max = 150, message = "Diploma name must be 150 characters or fewer.")
        String diplomaName,

        Long targetTermId,

        @Size(max = 500, message = "Note must be 500 characters or fewer.")
        String studentNote
) {}