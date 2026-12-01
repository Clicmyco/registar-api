package com.hsis.registrarapi.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TuitionPaymentDto(
        Long id,
        String receiptNumber,
        String termCode,
        String termName,
        BigDecimal amount,
        String paymentMethod,
        String referenceNumber,
        String note,
        String recordedByEmail,
        LocalDateTime paidAt
) {}