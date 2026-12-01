package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.AuditLogDto;
import com.hsis.registrarapi.entity.AuditLog;
import com.hsis.registrarapi.repository.AuditLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AuditLogComplianceIntegrationTest {

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Test
    void searchLogs_filtersByCategoryActorEmailDateRangeAndRejectsInvertedDates() {
        auditLogRepository.save(new AuditLog(
                "audcomp.reg@university.edu",
                "PROCTOR_SHEET_GENERATED",
                "Course",
                "Generated proctor sheet for CS410"
        ));
        auditLogRepository.save(new AuditLog(
                "audcomp.admin@university.edu",
                "BULK_IMPORT_EXECUTED",
                "Course",
                "Bulk imported 2 course(s)"
        ));

        LocalDate today = LocalDate.now();

        List<AuditLogDto> filtered = auditLogService.searchLogs(
                "EXAM",
                "CS410",
                "audcomp.reg@university.edu",
                today,
                today
        );
        assertEquals(1, filtered.size());
        assertEquals("PROCTOR_SHEET_GENERATED", filtered.get(0).action());
        assertEquals("audcomp.reg@university.edu", filtered.get(0).actorEmail());

        List<AuditLogDto> futureRange = auditLogService.searchLogs(
                "EXAM",
                "CS410",
                "audcomp.reg@university.edu",
                today.plusDays(1),
                today.plusDays(5)
        );
        assertTrue(futureRange.isEmpty());

        RuntimeException dateEx = assertThrows(
                RuntimeException.class,
                () -> auditLogService.searchLogs(
                        "ALL",
                        null,
                        null,
                        today.plusDays(2),
                        today
                )
        );
        assertEquals("From date cannot be after To date.", dateEx.getMessage());
    }

    @Test
    void exportLogsCsv_formatsRfc4180EscapingAndRecordsExportAuditEvent() {
        auditLogRepository.save(new AuditLog(
                "audcomp.admin@university.edu",
                "BULK_IMPORT_EXECUTED",
                "Course",
                "Imported \"CS410, CS420\" catalog batch"
        ));

        LocalDate today = LocalDate.now();
        String csv = auditLogService.exportLogsCsv(
                "IMPORT",
                "CS410",
                "audcomp.admin@university.edu",
                today,
                today
        );

        assertTrue(csv.startsWith("id,timestamp,action,targetEntity,actorEmail,details\n"));
        assertTrue(csv.contains("\"Imported \"\"CS410, CS420\"\" catalog batch\""));

        List<AuditLogDto> exportEvents = auditLogService.searchLogs(
                "ALL",
                "AUDIT_LOGS_EXPORTED",
                null,
                today,
                today
        );
        assertFalse(exportEvents.isEmpty());
        assertEquals("AUDIT_LOGS_EXPORTED", exportEvents.get(0).action());
    }
}