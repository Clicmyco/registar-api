package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.TermStandingSummaryDto;
import com.hsis.registrarapi.service.AcademicStandingService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@RestController
@RequestMapping("/api/academic-standing")
public class AcademicStandingController {

    private final AcademicStandingService academicStandingService;

    public AcademicStandingController(AcademicStandingService academicStandingService) {
        this.academicStandingService = academicStandingService;
    }

    @GetMapping("/term/{termId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> previewTermStanding(@PathVariable Long termId) {
        try {
            TermStandingSummaryDto summary = academicStandingService.previewTermStanding(termId);
            return ResponseEntity.ok(summary);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/evaluate/{termId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> evaluateTermStanding(
            @PathVariable Long termId,
            @RequestParam(defaultValue = "true") boolean placeProbationHolds,
            Principal principal) {
        try {
            TermStandingSummaryDto summary = academicStandingService.evaluateAndCommitTermStanding(
                    termId,
                    placeProbationHolds,
                    principal.getName()
            );
            return ResponseEntity.ok(summary);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}