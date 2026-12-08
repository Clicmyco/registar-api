package com.hsis.registrarapi.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsis.registrarapi.dto.CreateTuitionChargeRequestDto;
import com.hsis.registrarapi.dto.RecordTuitionPaymentRequestDto;
import com.hsis.registrarapi.dto.StudentAccountSummaryDto;
import com.hsis.registrarapi.dto.StudentTuitionStatementDto;
import com.hsis.registrarapi.service.ChapaPaymentService;
import com.hsis.registrarapi.service.TuitionBillingService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tuition")
public class TuitionBillingController {

    private static final MediaType TEXT_CSV_UTF8 =
            new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final TuitionBillingService tuitionBillingService;
    private final ChapaPaymentService chapaPaymentService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public TuitionBillingController(
            TuitionBillingService tuitionBillingService,
            ChapaPaymentService chapaPaymentService) {
        this.tuitionBillingService = tuitionBillingService;
        this.chapaPaymentService = chapaPaymentService;
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<StudentTuitionStatementDto> getMyTuitionStatement(Principal principal) {
        return ResponseEntity.ok(tuitionBillingService.getMyStatement(principal.getName()));
    }

    @PostMapping("/chapa/initialize")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<?> initializeChapaPayment(
            @RequestBody(required = false) Map<String, Object> body,
            Principal principal) {
        try {
            BigDecimal amount = (body != null && body.get("amount") != null && !body.get("amount").toString().isBlank())
                    ? new BigDecimal(body.get("amount").toString().trim())
                    : null;
            Long termId = (body != null && body.get("termId") != null && !body.get("termId").toString().isBlank())
                    ? Long.valueOf(body.get("termId").toString().trim())
                    : null;

            return ResponseEntity.ok(
                    chapaPaymentService.initializeStudentTuitionPayment(
                            principal.getName(),
                            amount,
                            termId
                    )
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/chapa/verify/{txRef}")
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<?> verifyChapaPayment(
            @PathVariable String txRef,
            @RequestParam(required = false) Long termId,
            Principal principal) {
        try {
            return ResponseEntity.ok(
                    chapaPaymentService.verifyAndRecordStudentPayment(
                            principal.getName(),
                            txRef,
                            termId
                    )
            );
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @RequestMapping(value = "/chapa/webhook", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<?> handleChapaWebhook(
            @RequestParam(name = "merchant_reference", required = false) String merchantRefParam,
            @RequestParam(name = "trx_ref", required = false) String trxRefParam,
            @RequestParam(name = "tx_ref", required = false) String txRefParam,
            @RequestHeader(name = "x-chapa-signature", required = false) String signature,
            @RequestBody(required = false) byte[] rawBody,
            HttpServletRequest request) {
        if ("POST".equalsIgnoreCase(request.getMethod())
                && !chapaPaymentService.isValidWebhookSignature(rawBody, signature)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Invalid signature"));
        }
        try {
            JsonNode payload = (rawBody == null || rawBody.length == 0)
                    ? objectMapper.createObjectNode()
                    : objectMapper.readTree(rawBody);

            // Failed or cancelled payment events need no action
            String event = payload.path("event").asText("");
            if (!event.isBlank() && !"payment.success".equalsIgnoreCase(event)) {
                return ResponseEntity.ok(Map.of("status", "ignored"));
            }

            String resolvedRef = firstNonBlank(
                    merchantRefParam,
                    trxRefParam,
                    txRefParam,
                    payload.path("merchant_reference").asText(""),
                    payload.path("data").path("merchant_reference").asText(""),
                    payload.path("tx_ref").asText(""),
                    payload.path("trx_ref").asText(""));
            if (resolvedRef == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Missing merchant_reference"));
            }
            chapaPaymentService.verifyAndRecordByTxRef(resolvedRef, null);
            return ResponseEntity.ok(Map.of("status", "verified"));
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(Map.of("message", "Invalid webhook payload"));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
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