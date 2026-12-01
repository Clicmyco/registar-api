package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.service.ReportExportService;
import com.hsis.registrarapi.service.ReportExportService.CsvExportPayload;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.Principal;

@RestController
@RequestMapping("/api/reports")
public class ReportExportController {

    private static final MediaType TEXT_CSV_UTF8 =
            new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ReportExportService reportExportService;

    public ReportExportController(ReportExportService reportExportService) {
        this.reportExportService = reportExportService;
    }

    @GetMapping("/course/{courseId}/roster.csv")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR', 'INSTRUCTOR')")
    public ResponseEntity<?> downloadCourseRosterCsv(
            @PathVariable Long courseId,
            Authentication authentication) {
        try {
            boolean hasFullRosterAccess = authentication != null
                    && authentication.getAuthorities().stream().anyMatch(a ->
                            "ROLE_ADMIN".equals(a.getAuthority())
                                    || "ROLE_REGISTRAR".equals(a.getAuthority())
                                    || "ROLE_ADVISOR".equals(a.getAuthority()));

            CsvExportPayload payload = reportExportService.exportCourseRosterCsv(
                    courseId,
                    authentication.getName(),
                    hasFullRosterAccess
            );
            return buildCsvResponse(payload);
        } catch (RuntimeException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Access denied")) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(e.getMessage());
            }
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/term/{termId}/standing.csv")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> downloadTermStandingCsv(
            @PathVariable Long termId,
            Principal principal) {
        try {
            CsvExportPayload payload = reportExportService.exportTermAcademicStandingCsv(
                    termId,
                    principal.getName()
            );
            return buildCsvResponse(payload);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/courses/utilization.csv")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> downloadCourseUtilizationCsv(
            @RequestParam(required = false) Long termId,
            Principal principal) {
        try {
            CsvExportPayload payload = reportExportService.exportCourseUtilizationCsv(
                    termId,
                    principal.getName()
            );
            return buildCsvResponse(payload);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    private ResponseEntity<byte[]> buildCsvResponse(CsvExportPayload payload) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename(payload.filename()).build()
        );
        return new ResponseEntity<>(payload.content(), headers, HttpStatus.OK);
    }
}