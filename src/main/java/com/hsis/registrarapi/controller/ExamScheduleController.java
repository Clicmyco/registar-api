package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.ExamConflictMatrixDto;
import com.hsis.registrarapi.dto.InstructorExamProctorSheetDto;
import com.hsis.registrarapi.dto.StudentExamAdmissionSlipDto;
import com.hsis.registrarapi.service.ExamScheduleService;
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
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/exams")
public class ExamScheduleController {

    private static final MediaType TEXT_CSV_UTF8 =
            new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ExamScheduleService examScheduleService;

    public ExamScheduleController(ExamScheduleService examScheduleService) {
        this.examScheduleService = examScheduleService;
    }

    @GetMapping("/conflicts")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
    public ResponseEntity<ExamConflictMatrixDto> getExamConflictMatrix(
            @RequestParam(required = false) Long termId) {
        return ResponseEntity.ok(examScheduleService.getConflictMatrix(termId));
    }

    @GetMapping("/export.csv")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
    public ResponseEntity<byte[]> exportMasterExamTimetableCsv(
            @RequestParam(required = false) Long termId) {
        String csv = examScheduleService.exportMasterExamTimetableCsv(termId);
        String filename = "hsis_final_exam_timetable_" + LocalDate.now() + ".csv";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename(filename).build()
        );
        return new ResponseEntity<>(csv.getBytes(StandardCharsets.UTF_8), headers, HttpStatus.OK);
    }

    @GetMapping("/my-schedule")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<StudentExamAdmissionSlipDto> getMyExamSchedule(
            @RequestParam(required = false) Long termId,
            Principal principal) {
        return ResponseEntity.ok(
                examScheduleService.getStudentExamSchedule(principal.getName(), termId)
        );
    }

    @GetMapping("/instructor/my-exams")
    @PreAuthorize("hasRole('INSTRUCTOR')")
    public ResponseEntity<List<InstructorExamProctorSheetDto>> getInstructorExamSchedule(
            Principal principal) {
        return ResponseEntity.ok(
                examScheduleService.getInstructorExamSchedule(principal.getName())
        );
    }

    @GetMapping("/course/{courseId}/proctor-sheet")
    @PreAuthorize("hasAnyRole('INSTRUCTOR', 'REGISTRAR', 'ADMIN')")
    public ResponseEntity<?> getProctorSignInSheet(
            @PathVariable Long courseId,
            Authentication authentication) {
        try {
            boolean hasFullAccess = authentication != null
                    && authentication.getAuthorities().stream().anyMatch(a ->
                            "ROLE_ADMIN".equals(a.getAuthority())
                                    || "ROLE_REGISTRAR".equals(a.getAuthority()));

            return ResponseEntity.ok(
                    examScheduleService.getProctorSignInSheet(
                            courseId,
                            authentication.getName(),
                            hasFullAccess
                    )
            );
        } catch (RuntimeException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Access denied")) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(e.getMessage());
            }
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}