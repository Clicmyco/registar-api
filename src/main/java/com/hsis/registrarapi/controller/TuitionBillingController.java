package com.hsis.registrarapi.controller;

import com.hsis.registrarapi.dto.CreateTuitionChargeRequestDto;
import com.hsis.registrarapi.dto.RecordTuitionPaymentRequestDto;
import com.hsis.registrarapi.dto.StudentAccountSummaryDto;
import com.hsis.registrarapi.dto.StudentTuitionStatementDto;
import com.hsis.registrarapi.service.TuitionBillingService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/tuition")
public class TuitionBillingController {

    private static final MediaType TEXT_CSV_UTF8 =
            new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final TuitionBillingService tuitionBillingService;

    public TuitionBillingController(TuitionBillingService tuitionBillingService) {
        this.tuitionBillingService = tuitionBillingService;
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<StudentTuitionStatementDto> getMyTuitionStatement(Principal principal) {
        return ResponseEntity.ok(tuitionBillingService.getMyStatement(principal.getName()));
    }

    @GetMapping("/students/{studentId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR', 'ADVISOR')")
    public ResponseEntity<?> getStudentTuitionStatement(@PathVariable Long studentId) {
        try {
            return ResponseEntity.ok(tuitionBillingService.getStudentStatement(studentId));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/ledger")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<List<StudentAccountSummaryDto>> getBursarLedger(
            @RequestParam(required = false) String query) {
        return ResponseEntity.ok(tuitionBillingService.getBursarLedger(query));
    }

    @GetMapping("/ledger/export.csv")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<byte[]> exportBursarLedgerCsv() {
        String csv = tuitionBillingService.exportBursarLedgerCsv();
        String filename = "hsis_bursar_tuition_ledger_" + LocalDate.now() + ".csv";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_CSV_UTF8);
        headers.setContentDisposition(
                ContentDisposition.attachment().filename(filename).build()
        );
        return new ResponseEntity<>(csv.getBytes(StandardCharsets.UTF_8), headers, HttpStatus.OK);
    }

    @PostMapping("/charges")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> assessCharge(
            @RequestBody CreateTuitionChargeRequestDto request,
            Principal principal) {
        try {
            return ResponseEntity.ok(
                    tuitionBillingService.assessCustomCharge(request, principal.getName())
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/payments")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> recordPayment(
            @RequestBody RecordTuitionPaymentRequestDto request,
            Principal principal) {
        try {
            return ResponseEntity.ok(
                    tuitionBillingService.recordPayment(request, principal.getName())
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/students/{studentId}/sync-hold")
    @PreAuthorize("hasAnyRole('ADMIN', 'REGISTRAR')")
    public ResponseEntity<?> syncFinancialHold(
            @PathVariable Long studentId,
            Principal principal) {
        try {
            return ResponseEntity.ok(
                    tuitionBillingService.syncFinancialHoldForStudent(studentId, principal.getName())
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}