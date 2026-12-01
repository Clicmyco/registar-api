package com.hsis.registrarapi.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TuitionChargeDto(
        Long id,
        String chargeType,
        String description,
        String courseCode,
        String termCode,
        String termName,
        Integer credits,
        BigDecimal amount,
        String createdByEmail,
        LocalDateTime createdAt
) {}