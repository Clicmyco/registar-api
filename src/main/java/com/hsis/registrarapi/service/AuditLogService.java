package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.AuditLogDto;
import com.hsis.registrarapi.entity.AuditLog;
import com.hsis.registrarapi.repository.AuditLogRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class AuditLogService {

    private static final DateTimeFormatter CSV_TS_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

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
        return searchLogs(rawCategory, rawQuery, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<AuditLogDto> searchLogs(
            String rawCategory,
            String rawQuery,
            String rawActorEmail,
            LocalDate fromDate,
            LocalDate toDate) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw new RuntimeException("From date cannot be after To date.");
        }

        String category = rawCategory == null ? "ALL" : rawCategory.trim().toUpperCase();
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase();
        String actorFilter = rawActorEmail == null ? "" : rawActorEmail.trim().toLowerCase();

        return auditLogRepository.findTop1000ByOrderByTimestampDesc().stream()
                .filter(entry -> matchesCategory(entry, category))
                .filter(entry -> matchesActor(entry, actorFilter))
                .filter(entry -> matchesDateRange(entry, fromDate, toDate))
                .filter(entry -> matchesQuery(entry, query))
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public String exportLogsCsv(
            String rawCategory,
            String rawQuery,
            String rawActorEmail,
            LocalDate fromDate,
            LocalDate toDate) {
        List<AuditLogDto> matching = searchLogs(rawCategory, rawQuery, rawActorEmail, fromDate, toDate);

        StringBuilder csv = new StringBuilder();
        csv.append("id,timestamp,action,targetEntity,actorEmail,details\n");
        for (AuditLogDto row : matching) {
            csv.append(row.id() != null ? row.id() : "").append(',')
                    .append(escapeCsv(row.timestamp() != null ? row.timestamp().format(CSV_TS_FORMATTER) : "")).append(',')
                    .append(escapeCsv(row.action())).append(',')
                    .append(escapeCsv(row.targetEntity())).append(',')
                    .append(escapeCsv(row.actorEmail())).append(',')
                    .append(escapeCsv(row.details()))
                    .append('\n');
        }

        String categoryLabel = (rawCategory == null || rawCategory.isBlank())
                ? "ALL"
                : rawCategory.trim().toUpperCase();
        log(
                "AUDIT_LOGS_EXPORTED",
                "AuditLog",
                "Exported " + matching.size() + " audit log record(s) [category=" + categoryLabel
                        + (fromDate != null ? ", from=" + fromDate : "")
                        + (toDate != null ? ", to=" + toDate : "")
                        + "]"
        );

        return csv.toString();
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
            case "EXAM" -> action.contains("EXAM") || action.contains("PROCTOR");
            case "IMPORT" -> action.contains("IMPORT");
            case "USER" -> action.contains("ROLE")
                    || action.contains("USER")
                    || action.contains("PASSWORD")
                    || action.contains("PROFILE")
                    || "USER".equals(target);
            default -> action.contains(category) || target.contains(category);
        };
    }

    private boolean matchesActor(AuditLog entry, String lowerActor) {
        if (lowerActor.isEmpty()) {
            return true;
        }
        return containsIgnoreCase(entry.getActorEmail(), lowerActor);
    }

    private boolean matchesDateRange(AuditLog entry, LocalDate fromDate, LocalDate toDate) {
        if (fromDate == null && toDate == null) {
            return true;
        }
        if (entry.getTimestamp() == null) {
            return false;
        }
        LocalDate entryDate = entry.getTimestamp().toLocalDate();
        if (fromDate != null && entryDate.isBefore(fromDate)) {
            return false;
        }
        if (toDate != null && entryDate.isAfter(toDate)) {
            return false;
        }
        return true;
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

    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuotes = value.contains(",")
                || value.contains("\"")
                || value.contains("\n")
                || value.contains("\r");
        String escaped = value.replace("\"", "\"\"");
        return needsQuotes ? "\"" + escaped + "\"" : escaped;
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