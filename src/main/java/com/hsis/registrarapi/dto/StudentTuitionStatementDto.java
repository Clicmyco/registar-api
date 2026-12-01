package com.hsis.registrarapi.dto;

import java.math.BigDecimal;
import java.util.List;

public record StudentTuitionStatementDto(
        Long studentId,
        String studentName,
        String studentEmail,
        BigDecimal tuitionRatePerCredit,
        BigDecimal termRegistrationFee,
        BigDecimal autoHoldThreshold,
        int activeEnrolledCredits,
        BigDecimal totalCharges,
        BigDecimal totalCreditsAndWaivers,
        BigDecimal netAssessed,
        BigDecimal totalPaid,
        BigDecimal currentBalance,
        boolean hasFinancialHold,
        String activeFinancialHoldReason,
        List<TuitionChargeDto> charges,
        List<TuitionPaymentDto> payments
) {}