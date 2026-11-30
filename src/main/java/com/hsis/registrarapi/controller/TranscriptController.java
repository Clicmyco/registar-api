package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.TranscriptDispatchRequestDto;
import com.hsis.registrarapi.dto.TranscriptDispatchResponseDto;
import com.hsis.registrarapi.service.TranscriptPdfService;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@RestController
@RequestMapping("/api/transcripts")
public class TranscriptController {

    private final TranscriptPdfService transcriptPdfService;

    public TranscriptController(TranscriptPdfService transcriptPdfService) {
        this.transcriptPdfService = transcriptPdfService;
    }

    @GetMapping("/my-pdf")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<byte[]> downloadMyTranscriptPdf(Principal principal) {
        byte[] pdfBytes = transcriptPdfService.generateTranscriptPdfForEmail(principal.getName());
        return buildPdfResponse(pdfBytes, "Official_Transcript.pdf");
    }

    @GetMapping("/student/{studentId}/pdf")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
    public ResponseEntity<byte[]> downloadStudentTranscriptPdf(@PathVariable Long studentId) {
        byte[] pdfBytes = transcriptPdfService.generateTranscriptPdfForStudentId(studentId);
        return buildPdfResponse(pdfBytes, "Official_Transcript_Student_" + studentId + ".pdf");
    }

    @PostMapping("/my-dispatch")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<?> dispatchMyTranscript(
            @Valid @RequestBody TranscriptDispatchRequestDto request,
            Principal principal) {
        try {
            TranscriptDispatchResponseDto result =
                    transcriptPdfService.dispatchTranscriptForEmail(principal.getName(), request);
            return ResponseEntity.ok(result);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/student/{studentId}/dispatch")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> dispatchStudentTranscript(
            @PathVariable Long studentId,
            @Valid @RequestBody TranscriptDispatchRequestDto request,
            Principal principal) {
        try {
            TranscriptDispatchResponseDto result =
                    transcriptPdfService.dispatchTranscriptForStudentId(
                            studentId, request, principal.getName()
                    );
            return ResponseEntity.ok(result);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    private ResponseEntity<byte[]> buildPdfResponse(byte[] pdfBytes, String filename) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename(filename).build()
        );
        return ResponseEntity.ok().headers(headers).body(pdfBytes);
    }

    @GetMapping("/my-diploma-pdf")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<?> downloadMyDiplomaPdf(Principal principal) {
        try {
            byte[] pdfBytes = transcriptPdfService.generateDiplomaPdfForEmail(principal.getName());
            return buildPdfResponse(pdfBytes, "Official_Diploma_Certificate.pdf");
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/student/{studentId}/diploma-pdf")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
    public ResponseEntity<?> downloadStudentDiplomaPdf(@PathVariable Long studentId) {
        try {
            byte[] pdfBytes = transcriptPdfService.generateDiplomaPdfForStudentId(studentId);
            return buildPdfResponse(pdfBytes, "Official_Diploma_Student_" + studentId + ".pdf");
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}