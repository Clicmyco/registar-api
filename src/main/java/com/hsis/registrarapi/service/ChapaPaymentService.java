package com.hsis.registrarapi.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hsis.registrarapi.dto.StudentTuitionStatementDto;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@Service
public class ChapaPaymentService {

    private static final Logger log = LoggerFactory.getLogger(ChapaPaymentService.class);

    private final UserRepository userRepository;
    private final TuitionBillingService tuitionBillingService;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;
    private final Map<String, BigDecimal> mockPendingTransactions = new ConcurrentHashMap<>();

    @Value("${chapa.base-url:https://api.chapa.global/v2}")
    private String chapaBaseUrl;

    @Value("${chapa.secret-key:}")
    private String chapaSecretKey;

    @Value("${app.api-url:http://localhost:8080}")
    private String apiUrl;

    @Value("${app.web-url:http://localhost:3005}")
    private String webUrl;

    @Value("${chapa.webhook-secret:}")
    private String chapaWebhookSecret;

    @Value("${chapa.mock-enabled:false}")
    private boolean chapaMockEnabled;

    public ChapaPaymentService(
            UserRepository userRepository,
            TuitionBillingService tuitionBillingService,
            AuditLogService auditLogService) {
        this.userRepository = userRepository;
        this.tuitionBillingService = tuitionBillingService;
        this.auditLogService = auditLogService;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    public Map<String, Object> initializeStudentTuitionPayment(
            String studentEmail,
            BigDecimal requestedAmount,
            Long termId) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));

        StudentTuitionStatementDto statement = tuitionBillingService.getStudentStatement(student.getId());
        BigDecimal currentBalance = statement.currentBalance();

        if (currentBalance.compareTo(BigDecimal.ZERO) <= 0) {
            throw new RuntimeException("Your tuition account has no outstanding balance due.");
        }

        BigDecimal amountToPay = (requestedAmount != null && requestedAmount.compareTo(BigDecimal.ZERO) > 0)
                ? requestedAmount.setScale(2, RoundingMode.HALF_UP)
                : currentBalance;

        if (amountToPay.compareTo(BigDecimal.ONE) < 0) {
            throw new RuntimeException("Minimum Chapa payment amount is 1.00 ETB.");
        }

        // Chapa API v2 enforces <= 20 characters for merchant_reference
        String merchantRef = "HC-" + student.getId() + "-" + Long.toString(System.currentTimeMillis(), 36);

        String apiBase = stripTrailingSlashes(apiUrl);
        String webBase = stripTrailingSlashes(webUrl);

        String returnUrl = webBase + "/billing?tx_ref="
                + URLEncoder.encode(merchantRef, StandardCharsets.UTF_8)
                + (termId != null ? "&chapa_term_id=" + termId : "");

        if (chapaMockEnabled) {
            mockPendingTransactions.put(merchantRef, amountToPay);
            auditLogService.log(
                    "CHAPA_SANDBOX_INITIALIZED",
                    "TuitionPayment",
                    "Initialized simulated Chapa checkout " + merchantRef + " (" + amountToPay.toPlainString()
                            + " ETB) for " + student.getEmail()
            );

            Map<String, Object> mockResult = new LinkedHashMap<>();
            mockResult.put("txRef", merchantRef);
            mockResult.put("amount", amountToPay);
            mockResult.put("currency", "ETB");
            mockResult.put("checkoutUrl", returnUrl);
            return mockResult;
        }

        ensureConfigured();

        long amountInCents = amountToPay
                .multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        String firstName = (student.getFirstName() != null && !student.getFirstName().isBlank())
                ? student.getFirstName().trim()
                : "Student";
        String lastName = (student.getLastName() != null && !student.getLastName().isBlank())
                ? student.getLastName().trim()
                : "HSIS";

        Map<String, Object> customer = new LinkedHashMap<>();
        customer.put("first_name", firstName);
        customer.put("last_name", lastName);
        customer.put("email", student.getEmail());

        Map<String, Object> customization = new LinkedHashMap<>();
        customization.put("title", "HSIS Tuition");
        customization.put("description", "University tuition and fees payment");

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("student_id", String.valueOf(student.getId()));
        if (termId != null) {
            meta.put("term_id", String.valueOf(termId));
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("amount", amountInCents);
        payload.put("currency", "ETB");
        payload.put("merchant_reference", merchantRef);
        payload.put("customer", customer);
        payload.put("meta", meta);
        payload.put("customization", customization);

        // Only public https:// URLs are sent to Chapa
        if (apiBase.startsWith("https://")) {
            payload.put("callback_url", apiBase + "/api/tuition/chapa/webhook");
        }
        if (webBase.startsWith("https://")) {
            payload.put("return_url", returnUrl);
        }

        log.info("Chapa init ref={} callback_url={} return_url={}",
                merchantRef, payload.get("callback_url"), payload.get("return_url"));

        try {
            String requestBody = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(chapaBaseUrl.replaceAll("/+$", "") + "/payments/hosted"))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + chapaSecretKey.trim())
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(response.body());

            String status = root.path("status").asText("");
            String checkoutUrl = root.path("data").path("checkout_url").asText("");

            if (response.statusCode() < 200 || response.statusCode() >= 300
                    || !"success".equalsIgnoreCase(status) || checkoutUrl.isBlank()) {
                String msg = root.path("message").asText("Chapa rejected transaction initialization.");
                log.warn("Chapa init rejected: HTTP {} body={}", response.statusCode(), response.body());
                throw new RuntimeException("Chapa initialization failed: " + msg);
            }

            auditLogService.log(
                    "CHAPA_PAYMENT_INITIALIZED",
                    "TuitionPayment",
                    "Initialized Chapa v2 checkout " + merchantRef + " (" + amountToPay.toPlainString()
                            + " ETB) for " + student.getEmail()
            );

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("txRef", merchantRef);
            result.put("amount", amountToPay);
            result.put("currency", "ETB");
            result.put("checkoutUrl", checkoutUrl);
            return result;
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new RuntimeException("Unable to reach Chapa payment gateway (" + extractExceptionDetail(ex) + ")");
        }
    }

    public StudentTuitionStatementDto verifyAndRecordStudentPayment(
            String studentEmail,
            String txRef,
            Long termId) {
        Long studentIdFromRef = parseStudentIdFromTxRef(txRef);
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));

        if (!student.getId().equals(studentIdFromRef)) {
            throw new RuntimeException("Transaction reference does not belong to your student account.");
        }

        return verifyAndRecordByTxRef(txRef, termId);
    }

    /**
     * Checks Chapa's x-chapa-signature header (hex HMAC-SHA256 of the raw body).
     * Skipped while no webhook secret is configured; every payment is still verified with Chapa.
     */
    public boolean isValidWebhookSignature(byte[] rawBody, String signature) {
        if (chapaWebhookSecret == null || chapaWebhookSecret.isBlank()) {
            return true;
        }
        if (rawBody == null || signature == null) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(chapaWebhookSecret.trim().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = HexFormat.of().formatHex(mac.doFinal(rawBody));
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    signature.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Unable to check webhook signature.", ex);
        }
    }

    // synchronized: the webhook and the student's return can arrive together; the lock makes the
    // duplicate check in recordChapaVerifiedPayment reliable (single backend instance).
    public synchronized StudentTuitionStatementDto verifyAndRecordByTxRef(String txRef, Long termId) {
        if (txRef == null || txRef.isBlank()) {
            throw new RuntimeException("Transaction reference is required.");
        }

        String cleanedRef = txRef.trim();
        Long studentId = parseStudentIdFromTxRef(cleanedRef);

        if (chapaMockEnabled) {
            BigDecimal simulatedAmount = mockPendingTransactions.remove(cleanedRef);
            if (simulatedAmount == null) {
                return tuitionBillingService.getStudentStatement(studentId);
            }
            return tuitionBillingService.recordChapaVerifiedPayment(
                    studentId,
                    cleanedRef,
                    "SIM-" + System.currentTimeMillis(),
                    "Chapa Sandbox (Simulated)",
                    simulatedAmount,
                    termId
            );
        }

        ensureConfigured();

        try {
            String encodedRef = URLEncoder.encode(cleanedRef, StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(chapaBaseUrl.replaceAll("/+$", "") + "/payments/" + encodedRef + "/verify"))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + chapaSecretKey.trim())
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(response.body());

            String outerStatus = root.path("status").asText("");
            JsonNode data = root.path("data");
            String txStatus = data.path("status").asText("");

            if (response.statusCode() < 200 || response.statusCode() >= 300
                    || !"success".equalsIgnoreCase(outerStatus)
                    || !"SUCCESS".equalsIgnoreCase(txStatus)) {
                String msg = root.path("message").asText("Transaction is not completed yet.");
                throw new RuntimeException("Chapa verification pending/failed: " + msg);
            }

            if (!"ETB".equalsIgnoreCase(data.path("currency").asText(""))) {
                throw new RuntimeException("Verified Chapa payment currency is not ETB.");
            }
            if (!cleanedRef.equals(data.path("merchant_reference").asText(""))
                    && !cleanedRef.equals(data.path("chapa_reference").asText(""))) {
                throw new RuntimeException("Verified Chapa payment does not match this transaction reference.");
            }

            long paidAmountCents = data.path("amount").asLong(0L);
            if (paidAmountCents <= 0L) {
                throw new RuntimeException("Verified Chapa amount was zero.");
            }
            BigDecimal paidAmount = BigDecimal.valueOf(paidAmountCents)
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

            String chapaGatewayRef = data.path("chapa_reference").asText(
                    data.path("reference").asText("")
            );
            String paymentChannel = data.path("payment_method").asText(
                    data.path("method").asText("Chapa")
            );

            return tuitionBillingService.recordChapaVerifiedPayment(
                    studentId,
                    cleanedRef,
                    chapaGatewayRef,
                    paymentChannel,
                    paidAmount,
                    termId
            );
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new RuntimeException("Failed to verify Chapa transaction (" + extractExceptionDetail(ex) + ")");
        }
    }

    private String stripTrailingSlashes(String url) {
        return url.trim().replaceAll("/+$", "");
    }

    private String extractExceptionDetail(Exception ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String msg = root.getMessage();
        return (msg != null && !msg.isBlank())
                ? root.getClass().getSimpleName() + ": " + msg
                : root.getClass().getName();
    }

    private Long parseStudentIdFromTxRef(String txRef) {
        String[] parts = txRef.trim().split("-");
        // Supports v2 format: HC-{studentId}-{base36Timestamp}
        if (parts.length >= 3 && "HC".equalsIgnoreCase(parts[0])) {
            try {
                return Long.parseLong(parts[1]);
            } catch (NumberFormatException e) {
                throw new RuntimeException("Invalid student identifier in transaction reference.");
            }
        }
        // Supports legacy format: HSIS-CHAPA-{studentId}-{timestamp}
        if (parts.length >= 4 && "HSIS".equalsIgnoreCase(parts[0]) && "CHAPA".equalsIgnoreCase(parts[1])) {
            try {
                return Long.parseLong(parts[2]);
            } catch (NumberFormatException e) {
                throw new RuntimeException("Invalid student identifier in transaction reference.");
            }
        }
        throw new RuntimeException("Invalid HSIS Chapa transaction reference: " + txRef);
    }

    private void ensureConfigured() {
        if (chapaSecretKey == null || chapaSecretKey.isBlank()
                || chapaSecretKey.contains("replace-with-your-chapa")) {
            throw new RuntimeException(
                    "Chapa gateway is not configured yet. Set CHAPA_SECRET_KEY in your backend environment."
            );
        }
    }
}
