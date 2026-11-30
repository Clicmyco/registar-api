package com.hsis.registrarapi.dto;

import java.time.LocalDateTime;

public record AuditLogDto(
        Long id,
        String actorEmail,
        String action,
        String targetEntity,
        String details,
        LocalDateTime timestamp
) {}