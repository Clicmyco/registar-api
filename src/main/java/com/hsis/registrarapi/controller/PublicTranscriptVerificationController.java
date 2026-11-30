package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.TranscriptVerificationResponseDto;
import com.hsis.registrarapi.service.EnrollmentService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/public/transcripts")
public class PublicTranscriptVerificationController {

    private final EnrollmentService enrollmentService;

    public PublicTranscriptVerificationController(EnrollmentService enrollmentService) {
        this.enrollmentService = enrollmentService;
    }

    @GetMapping("/verify/{code}")
    public ResponseEntity<?> verifyTranscript(@PathVariable String code) {
        try {
            TranscriptVerificationResponseDto result = enrollmentService.verifyTranscriptCode(code);
            return ResponseEntity.ok(result);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                    "valid", false,
                    "message", e.getMessage() != null
                            ? e.getMessage()
                            : "No official transcript record matches this verification code."
            ));
        }
    }
}