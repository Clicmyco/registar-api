package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.Size;

public record ResolveOverridePetitionDto(
        boolean approved,

        Integer approvedMaxCredits,

        @Size(max = 400, message = "Reviewer note must be 400 characters or fewer.")
        String reviewerNote
) {}