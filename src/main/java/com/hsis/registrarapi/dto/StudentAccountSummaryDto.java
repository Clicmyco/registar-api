package com.hsis.registrarapi.dto;

import java.math.BigDecimal;

public record StudentAccountSummaryDto(
        Long studentId,
        String studentName,
        String studentEmail,
        int activeEnrolledCredits,
        BigDecimal netAssessed,
        BigDecimal totalPaid,
        BigDecimal currentBalance,
        boolean hasFinancialHold
) {}