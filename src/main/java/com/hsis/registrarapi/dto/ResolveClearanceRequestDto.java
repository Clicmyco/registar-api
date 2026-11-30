package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.Size;

public record ResolveClearanceRequestDto(
        boolean approved,

        @Size(max = 400, message = "Reviewer note must be 400 characters or fewer.")
        String reviewerNote
) {}