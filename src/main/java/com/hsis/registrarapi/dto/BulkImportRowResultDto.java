package com.hsis.registrarapi.dto;

public record BulkImportRowResultDto(
        int rowNumber,
        String identifier,
        String label,
        String status,
        String message
) {}