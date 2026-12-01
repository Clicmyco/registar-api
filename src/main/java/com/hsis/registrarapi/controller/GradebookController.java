package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.GradebookComponentRequestDto;
import com.hsis.registrarapi.dto.ScoreEntryRequestDto;
import com.hsis.registrarapi.service.GradebookService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/gradebook")
public class GradebookController {

    private final GradebookService gradebookService;

    public GradebookController(GradebookService gradebookService) {
        this.gradebookService = gradebookService;
    }

    @GetMapping("/course/{courseId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'INSTRUCTOR')")
    public ResponseEntity<?> getCourseGradebook(
            @PathVariable Long courseId,
            Authentication authentication) {
        try {
            return ResponseEntity.ok(
                    gradebookService.getCourseGradebook(
                            courseId,
                            authentication.getName(),
                            hasFullAccess(authentication)
                    )
            );
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    @PostMapping("/course/{courseId}/components")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'INSTRUCTOR')")
    public ResponseEntity<?> addComponent(
            @PathVariable Long courseId,
            @Valid @RequestBody GradebookComponentRequestDto request,
            Authentication authentication) {
        try {
            return ResponseEntity.ok(
                    gradebookService.addComponent(
                            courseId,
                            request,
                            authentication.getName(),
                            hasFullAccess(authentication)
                    )
            );
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    @DeleteMapping("/components/{componentId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'INSTRUCTOR')")
    public ResponseEntity<?> deleteComponent(
            @PathVariable Long componentId,
            Authentication authentication) {
        try {
            gradebookService.deleteComponent(
                    componentId,
                    authentication.getName(),
                    hasFullAccess(authentication)
            );
            return ResponseEntity.ok("Gradebook component removed.");
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    @PostMapping("/course/{courseId}/scores")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'INSTRUCTOR')")
    public ResponseEntity<?> saveScores(
            @PathVariable Long courseId,
            @Valid @RequestBody List<ScoreEntryRequestDto> entries,
            Authentication authentication) {
        try {
            return ResponseEntity.ok(
                    gradebookService.saveScores(
                            courseId,
                            entries,
                            authentication.getName(),
                            hasFullAccess(authentication)
                    )
            );
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    @PostMapping("/course/{courseId}/publish")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'INSTRUCTOR')")
    public ResponseEntity<?> publishFinalGrades(
            @PathVariable Long courseId,
            Authentication authentication) {
        try {
            return ResponseEntity.ok(
                    gradebookService.publishFinalGrades(
                            courseId,
                            authentication.getName(),
                            hasFullAccess(authentication)
                    )
            );
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    @GetMapping("/my-course/{courseId}")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<?> getMyCourseBreakdown(
            @PathVariable Long courseId,
            Principal principal) {
        try {
            return ResponseEntity.ok(
                    gradebookService.getStudentCourseBreakdown(courseId, principal.getName())
            );
        } catch (RuntimeException e) {
            return handleException(e);
        }
    }

    private boolean hasFullAccess(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())
                        || "ROLE_REGISTRAR".equals(a.getAuthority()));
    }

    private ResponseEntity<String> handleException(RuntimeException e) {
        if (e.getMessage() != null && e.getMessage().startsWith("Access denied")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(e.getMessage());
        }
        return ResponseEntity.badRequest().body(e.getMessage());
    }
}