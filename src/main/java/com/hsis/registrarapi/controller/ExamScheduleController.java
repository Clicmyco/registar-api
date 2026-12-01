package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.ExamConflictMatrixDto;
import com.hsis.registrarapi.dto.StudentExamAdmissionSlipDto;
import com.hsis.registrarapi.service.ExamScheduleService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@RestController
@RequestMapping("/api/exams")
public class ExamScheduleController {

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

    @GetMapping("/my-schedule")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<StudentExamAdmissionSlipDto> getMyExamSchedule(
            @RequestParam(required = false) Long termId,
            Principal principal) {
        return ResponseEntity.ok(
                examScheduleService.getStudentExamSchedule(principal.getName(), termId)
        );
    }
}