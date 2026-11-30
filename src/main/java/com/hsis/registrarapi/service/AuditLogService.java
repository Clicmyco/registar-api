package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.AuditLogDto;
import com.hsis.registrarapi.entity.AuditLog;
import com.hsis.registrarapi.repository.AuditLogRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    public AuditLogService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public void log(String action, String targetEntity, String details) {
        String actor = getCurrentUserEmail();
        auditLogRepository.save(new AuditLog(actor, action, targetEntity, details));
    }

    @Transactional(readOnly = true)
    public List<AuditLog> getRecentLogs() {
        return auditLogRepository.findTop100ByOrderByTimestampDesc();
    }

    @Transactional(readOnly = true)
    public List<AuditLogDto> searchLogs(String rawCategory, String rawQuery) {
        String category = rawCategory == null ? "ALL" : rawCategory.trim().toUpperCase();
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase();

        return auditLogRepository.findTop250ByOrderByTimestampDesc().stream()
                .filter(entry -> matchesCategory(entry, category))
                .filter(entry -> matchesQuery(entry, query))
                .map(this::toDto)
                .toList();
    }

    private boolean matchesCategory(AuditLog entry, String category) {
        if (category.isEmpty() || "ALL".equals(category)) {
            return true;
        }
        String action = entry.getAction() != null ? entry.getAction().toUpperCase() : "";
        String target = entry.getTargetEntity() != null ? entry.getTargetEntity().toUpperCase() : "";

        return switch (category) {
            case "HOLD" -> action.contains("HOLD") || target.contains("HOLD");
            case "GRADE" -> action.contains("GRADE") || action.contains("BATCH");
            case "ENROLLMENT" -> action.contains("ENROLL")
                    || action.contains("DROP")
                    || action.contains("WAITLIST")
                    || action.contains("APPROV")
                    || action.contains("REJECT")
                    || "ENROLLMENT".equals(target);
            case "COURSE" -> action.contains("COURSE")
                    || action.contains("TERM")
                    || action.contains("INSTRUCTOR")
                    || "COURSE".equals(target)
                    || "ACADEMICTERM".equals(target);
            case "USER" -> action.contains("ROLE")
                    || action.contains("USER")
                    || action.contains("PASSWORD")
                    || action.contains("PROFILE")
                    || "USER".equals(target);
            default -> action.contains(category) || target.contains(category);
        };
    }

    private boolean matchesQuery(AuditLog entry, String query) {
        if (query.isEmpty()) {
            return true;
        }
        return containsIgnoreCase(entry.getActorEmail(), query)
                || containsIgnoreCase(entry.getAction(), query)
                || containsIgnoreCase(entry.getTargetEntity(), query)
                || containsIgnoreCase(entry.getDetails(), query);
    }

    private boolean containsIgnoreCase(String value, String lowerQuery) {
        return value != null && value.toLowerCase().contains(lowerQuery);
    }

    private AuditLogDto toDto(AuditLog entry) {
        return new AuditLogDto(
                entry.getId(),
                entry.getActorEmail(),
                entry.getAction(),
                entry.getTargetEntity(),
                entry.getDetails(),
                entry.getTimestamp()
        );
    }

    private String getCurrentUserEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return "SYSTEM";
        }
        return auth.getName();
    }
}