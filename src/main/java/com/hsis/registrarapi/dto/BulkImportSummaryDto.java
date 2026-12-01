package com.hsis.registrarapi.dto;

import java.util.List;

public record BulkImportSummaryDto(
        String importType,
        boolean dryRun,
        int totalRows,
        int validOrImportedCount,
        int skippedDuplicateCount,
        int errorCount,
        List<BulkImportRowResultDto> rows
) {}