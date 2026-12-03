package com.hsis.registrarapi.dto;

import jakarta.validation.constraints.Size;

public record UpdateUserBatchRequest(
        @Size(max = 40, message = "Batch name must be 40 characters or fewer.")
        String batch
) {}