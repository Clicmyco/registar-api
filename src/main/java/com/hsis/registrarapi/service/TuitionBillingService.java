package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.CreateTuitionChargeRequestDto;
import com.hsis.registrarapi.dto.RecordTuitionPaymentRequestDto;
import com.hsis.registrarapi.dto.StudentAccountSummaryDto;
import com.hsis.registrarapi.dto.StudentTuitionStatementDto;
import com.hsis.registrarapi.dto.TuitionChargeDto;
import com.hsis.registrarapi.dto.TuitionPaymentDto;
import com.hsis.registrarapi.entity.AcademicHold;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Course;
import com.hsis.registrarapi.entity.Enrollment;
import com.hsis.registrarapi.entity.TuitionCharge;
import com.hsis.registrarapi.entity.TuitionPayment;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicHoldRepository;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.EnrollmentRepository;
import com.hsis.registrarapi.repository.TuitionChargeRepository;
import com.hsis.registrarapi.repository.TuitionPaymentRepository;
import com.hsis.registrarapi.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class TuitionBillingService {

    public static final BigDecimal TUITION_RATE_PER_CREDIT = new BigDecimal("150.00");
    public static final BigDecimal TERM_REGISTRATION_FEE = new BigDecimal("75.00");
    public static final BigDecimal AUTO_HOLD_THRESHOLD = new BigDecimal("3000.00");
    public static final String BURSAR_SYSTEM_ACTOR = "BURSAR_AUTO_HOLD";

    private static final Set<String> VALID_CHARGE_TYPES = Set.of(
            "TUITION", "TERM_FEE", "LAB_FEE", "DROP_CREDIT", "WAIVER", "ADJUSTMENT"
    );
    private static final Set<String> VALID_PAYMENT_METHODS = Set.of(
            "BANK_TRANSFER", "CARD", "CASH", "SCHOLARSHIP", "MOBILE_MONEY","CHAPA"
    );
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final TuitionChargeRepository chargeRepository;
    private final TuitionPaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final AcademicTermRepository academicTermRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final AcademicHoldRepository holdRepository;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;

    public TuitionBillingService(
            TuitionChargeRepository chargeRepository,
            TuitionPaymentRepository paymentRepository,
            UserRepository userRepository,
            AcademicTermRepository academicTermRepository,
            EnrollmentRepository enrollmentRepository,
            AcademicHoldRepository holdRepository,
            AuditLogService auditLogService,
            NotificationService notificationService) {
        this.chargeRepository = chargeRepository;
        this.paymentRepository = paymentRepository;
        this.userRepository = userRepository;
        this.academicTermRepository = academicTermRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.holdRepository = holdRepository;
        this.auditLogService = auditLogService;
        this.notificationService = notificationService;
    }

    @Transactional
    public void assessEnrollmentApproval(Enrollment enrollment, String reviewerEmail) {
        User student = enrollment.getUser();
        Course course = enrollment.getCourse();
        AcademicTerm term = course.getTerm();

        BigDecimal tuitionAmount = TUITION_RATE_PER_CREDIT
                .multiply(BigDecimal.valueOf(course.getCredits()))
                .setScale(2, RoundingMode.HALF_UP);

        TuitionCharge tuitionCharge = new TuitionCharge();
        tuitionCharge.setStudent(student);
        tuitionCharge.setTerm(term);
        tuitionCharge.setCourse(course);
        tuitionCharge.setChargeType("TUITION");
        tuitionCharge.setDescription("Course tuition: " + course.getCourseCode() + " — " + course.getTitle());
        tuitionCharge.setCredits(course.getCredits());
        tuitionCharge.setAmount(tuitionAmount);
        tuitionCharge.setCreatedByEmail(reviewerEmail != null ? reviewerEmail : BURSAR_SYSTEM_ACTOR);
        tuitionCharge.setCreatedAt(LocalDateTime.now());
        chargeRepository.save(tuitionCharge);

        if (term != null) {
            BigDecimal netTermFee = chargeRepository.findByStudentIdOrderByCreatedAtDesc(student.getId()).stream()
                    .filter(c -> c.getTerm() != null && term.getId().equals(c.getTerm().getId()))
                    .filter(c -> "TERM_FEE".equalsIgnoreCase(c.getChargeType())
                            || ("DROP_CREDIT".equalsIgnoreCase(c.getChargeType())
                                && c.getDescription() != null
                                && c.getDescription().contains("Registration & Technology Fee")))
                    .map(TuitionCharge::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            if (netTermFee.compareTo(BigDecimal.ZERO) <= 0) {
                TuitionCharge termFee = new TuitionCharge();
                termFee.setStudent(student);
                termFee.setTerm(term);
                termFee.setChargeType("TERM_FEE");
                termFee.setDescription("Term Registration & Technology Fee (" + term.getCode() + ")");
                termFee.setAmount(TERM_REGISTRATION_FEE);
                termFee.setCreatedByEmail(reviewerEmail != null ? reviewerEmail : BURSAR_SYSTEM_ACTOR);
                termFee.setCreatedAt(LocalDateTime.now());
                chargeRepository.save(termFee);
            }
        }

        syncAutoFinancialHold(student, false, "Automatic assessment upon enrollment approval");
    }

    @Transactional
    public void assessEnrollmentDropCredit(Enrollment enrollment, String actorEmail) {
        User student = enrollment.getUser();
        Course course = enrollment.getCourse();
        AcademicTerm term = course.getTerm();

        BigDecimal creditAmount = TUITION_RATE_PER_CREDIT
                .multiply(BigDecimal.valueOf(course.getCredits()))
                .negate()
                .setScale(2, RoundingMode.HALF_UP);

        TuitionCharge dropCredit = new TuitionCharge();
        dropCredit.setStudent(student);
        dropCredit.setTerm(term);
        dropCredit.setCourse(course);
        dropCredit.setChargeType("DROP_CREDIT");
        dropCredit.setDescription("Tuition drop credit: " + course.getCourseCode() + " — " + course.getTitle());
        dropCredit.setCredits(-course.getCredits());
        dropCredit.setAmount(creditAmount);
        dropCredit.setCreatedByEmail(actorEmail != null ? actorEmail : BURSAR_SYSTEM_ACTOR);
        dropCredit.setCreatedAt(LocalDateTime.now());
        chargeRepository.save(dropCredit);

        if (term != null) {
            long remainingInTerm = enrollmentRepository.findByUserId(student.getId()).stream()
                    .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus()))
                    .filter(e -> e.getCourse().getTerm() != null
                            && term.getId().equals(e.getCourse().getTerm().getId()))
                    .count();

            if (remainingInTerm == 0) {
                BigDecimal netTermFee = chargeRepository.findByStudentIdOrderByCreatedAtDesc(student.getId()).stream()
                        .filter(c -> c.getTerm() != null && term.getId().equals(c.getTerm().getId()))
                        .filter(c -> "TERM_FEE".equalsIgnoreCase(c.getChargeType())
                                || ("DROP_CREDIT".equalsIgnoreCase(c.getChargeType())
                                    && c.getDescription() != null
                                    && c.getDescription().contains("Registration & Technology Fee")))
                        .map(TuitionCharge::getAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

                if (netTermFee.compareTo(BigDecimal.ZERO) > 0) {
                    TuitionCharge termFeeReversal = new TuitionCharge();
                    termFeeReversal.setStudent(student);
                    termFeeReversal.setTerm(term);
                    termFeeReversal.setChargeType("DROP_CREDIT");
                    termFeeReversal.setDescription("Term Registration & Technology Fee Reversal (" + term.getCode() + ")");
                    termFeeReversal.setAmount(netTermFee.negate());
                    termFeeReversal.setCreatedByEmail(actorEmail != null ? actorEmail : BURSAR_SYSTEM_ACTOR);
                    termFeeReversal.setCreatedAt(LocalDateTime.now());
                    chargeRepository.save(termFeeReversal);
                }
            }
        }

        syncAutoFinancialHold(student, false, "Tuition credit applied after course drop");
    }

    @Transactional
    public StudentTuitionStatementDto assessCustomCharge(CreateTuitionChargeRequestDto dto, String staffEmail) {
        if (dto == null || dto.studentId() == null) {
            throw new RuntimeException("Student ID is required.");
        }
        User student = userRepository.findById(dto.studentId())
                .orElseThrow(() -> new RuntimeException("Student not found with ID: " + dto.studentId()));

        String normalizedType = dto.chargeType() == null
                ? "ADJUSTMENT"
                : dto.chargeType().trim().toUpperCase(Locale.ROOT);
        if (!VALID_CHARGE_TYPES.contains(normalizedType)) {
            throw new RuntimeException("Invalid charge type: " + normalizedType);
        }

        if (dto.description() == null || dto.description().isBlank()) {
            throw new RuntimeException("Charge or waiver description is required.");
        }
        if (dto.amount() == null || dto.amount().compareTo(BigDecimal.ZERO) == 0) {
            throw new RuntimeException("Amount must be non-zero.");
        }

        BigDecimal normalizedAmount = dto.amount().setScale(2, RoundingMode.HALF_UP);
        if (("WAIVER".equals(normalizedType) || "DROP_CREDIT".equals(normalizedType))
                && normalizedAmount.compareTo(BigDecimal.ZERO) > 0) {
            normalizedAmount = normalizedAmount.negate();
        }

        AcademicTerm term = dto.termId() != null
                ? academicTermRepository.findById(dto.termId()).orElse(null)
                : academicTermRepository.findByActiveTrue().orElse(null);

        TuitionCharge charge = new TuitionCharge();
        charge.setStudent(student);
        charge.setTerm(term);
        charge.setChargeType(normalizedType);
        charge.setDescription(dto.description().trim());
        charge.setAmount(normalizedAmount);
        charge.setCreatedByEmail(staffEmail);
        charge.setCreatedAt(LocalDateTime.now());
        chargeRepository.save(charge);

        auditLogService.log(
                "TUITION_CHARGE_ASSESSED",
                "TuitionCharge",
                "Assessed " + normalizedType + " ($" + normalizedAmount + ") for " + student.getEmail()
                        + " (" + charge.getDescription() + ") by " + staffEmail
        );

        notificationService.createNotification(
                student,
                "Student Account Updated (" + normalizedType + ")",
                charge.getDescription() + ": $" + normalizedAmount.toPlainString(),
                "TUITION_UPDATE"
        );

        syncAutoFinancialHold(student, false, "Account balance updated by " + normalizedType);
        return getStudentStatement(student.getId());
    }

    @Transactional
    public StudentTuitionStatementDto recordPayment(RecordTuitionPaymentRequestDto dto, String staffEmail) {
        if (dto == null || dto.studentId() == null) {
            throw new RuntimeException("Student ID is required.");
        }
        User student = userRepository.findById(dto.studentId())
                .orElseThrow(() -> new RuntimeException("Student not found with ID: " + dto.studentId()));

        if (dto.amount() == null || dto.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new RuntimeException("Payment amount must be greater than $0.00.");
        }

        String method = dto.paymentMethod() == null
                ? "BANK_TRANSFER"
                : dto.paymentMethod().trim().toUpperCase(Locale.ROOT);
        if (!VALID_PAYMENT_METHODS.contains(method)) {
            throw new RuntimeException("Invalid payment method: " + method);
        }

        AcademicTerm term = dto.termId() != null
                ? academicTermRepository.findById(dto.termId()).orElse(null)
                : academicTermRepository.findByActiveTrue().orElse(null);

        BigDecimal cleanAmount = dto.amount().setScale(2, RoundingMode.HALF_UP);
        String receiptNumber = generateUniqueReceiptNumber();

        TuitionPayment payment = new TuitionPayment();
        payment.setReceiptNumber(receiptNumber);
        payment.setStudent(student);
        payment.setTerm(term);
        payment.setAmount(cleanAmount);
        payment.setPaymentMethod(method);
        payment.setReferenceNumber(
                dto.referenceNumber() != null && !dto.referenceNumber().isBlank()
                        ? dto.referenceNumber().trim()
                        : null
        );
        payment.setNote(
                dto.note() != null && !dto.note().isBlank()
                        ? dto.note().trim()
                        : null
        );
        payment.setRecordedByEmail(staffEmail);
        payment.setPaidAt(LocalDateTime.now());
        paymentRepository.save(payment);

        auditLogService.log(
                "TUITION_PAYMENT_RECORDED",
                "TuitionPayment",
                "Recorded payment receipt " + receiptNumber + " ($" + cleanAmount + " via " + method
                        + ") for " + student.getEmail() + " by " + staffEmail
        );

        notificationService.createNotification(
                student,
                "Payment Receipt Issued: " + receiptNumber,
                "Payment of $" + cleanAmount.toPlainString() + " (" + method + ") recorded on your student account.",
                "TUITION_UPDATE"
        );

        syncAutoFinancialHold(student, false, "Payment receipt " + receiptNumber + " recorded");
        return getStudentStatement(student.getId());
    }

     @Transactional
public StudentTuitionStatementDto recordChapaVerifiedPayment(
        Long studentId,
        String txRef,
        String chapaReference,
        String channel,
        BigDecimal verifiedAmount,
        Long termId) {
    User student = userRepository.findById(studentId)
            .orElseThrow(() -> new RuntimeException("Student not found with ID: " + studentId));

    // Idempotency guard: if txRef was already recorded, return current statement without double-crediting
    boolean alreadyRecorded = paymentRepository.findByStudentIdOrderByPaidAtDesc(studentId).stream()
            .anyMatch(p -> p.getReferenceNumber() != null
                    && p.getReferenceNumber().equalsIgnoreCase(txRef.trim()));
    if (alreadyRecorded) {
        return getStudentStatement(studentId);
    }

    AcademicTerm term = termId != null
            ? academicTermRepository.findById(termId).orElse(null)
            : academicTermRepository.findByActiveTrue().orElse(null);

    BigDecimal cleanAmount = verifiedAmount.setScale(2, RoundingMode.HALF_UP);
    String receiptNumber = generateUniqueReceiptNumber();

    StringBuilder noteBuilder = new StringBuilder("Chapa Online Payment");
    if (channel != null && !channel.isBlank()) {
        noteBuilder.append(" via ").append(channel.trim());
    }
    if (chapaReference != null && !chapaReference.isBlank()) {
        noteBuilder.append(" (Chapa Ref: ").append(chapaReference.trim()).append(")");
    }

    TuitionPayment payment = new TuitionPayment();
    payment.setReceiptNumber(receiptNumber);
    payment.setStudent(student);
    payment.setTerm(term);
    payment.setAmount(cleanAmount);
    payment.setPaymentMethod("CHAPA");
    payment.setReferenceNumber(txRef.trim());
    payment.setNote(noteBuilder.toString());
    payment.setRecordedByEmail("CHAPA_GATEWAY");
    payment.setPaidAt(LocalDateTime.now());
    paymentRepository.save(payment);

    auditLogService.log(
            "CHAPA_PAYMENT_VERIFIED",
            "TuitionPayment",
            "Verified Chapa payment " + txRef + " -> Receipt " + receiptNumber
                    + " (" + cleanAmount + " ETB) for " + student.getEmail()
    );

    notificationService.createNotification(
            student,
            "Chapa Payment Confirmed: " + receiptNumber,
            "Your Chapa payment of " + cleanAmount.toPlainString()
                    + " ETB has been verified and credited to your account.",
            "TUITION_UPDATE"
    );

    syncAutoFinancialHold(student, false, "Chapa payment " + receiptNumber + " verified");
    return getStudentStatement(student.getId());
}


    @Transactional
    public StudentTuitionStatementDto syncFinancialHoldForStudent(Long studentId, String staffEmail) {
        User student = userRepository.findById(studentId)
                .orElseThrow(() -> new RuntimeException("Student not found with ID: " + studentId));
        syncAutoFinancialHold(student, true, "Bursar balance audit by " + staffEmail);
        return getStudentStatement(student.getId());
    }

    @Transactional(readOnly = true)
    public StudentTuitionStatementDto getMyStatement(String studentEmail) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student not found."));
        return getStudentStatement(student.getId());
    }

    @Transactional(readOnly = true)
    public StudentTuitionStatementDto getStudentStatement(Long studentId) {
        User student = userRepository.findById(studentId)
                .orElseThrow(() -> new RuntimeException("Student not found with ID: " + studentId));

        List<TuitionCharge> chargeEntities = chargeRepository.findByStudentIdOrderByCreatedAtDesc(studentId);
        List<TuitionPayment> paymentEntities = paymentRepository.findByStudentIdOrderByPaidAtDesc(studentId);

        BigDecimal totalCharges = chargeEntities.stream()
                .map(TuitionCharge::getAmount)
                .filter(a -> a.compareTo(BigDecimal.ZERO) > 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalCreditsAndWaivers = chargeEntities.stream()
                .map(TuitionCharge::getAmount)
                .filter(a -> a.compareTo(BigDecimal.ZERO) < 0)
                .map(BigDecimal::abs)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal netAssessed = totalCharges.subtract(totalCreditsAndWaivers).setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalPaid = paymentEntities.stream()
                .map(TuitionPayment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal currentBalance = netAssessed.subtract(totalPaid).setScale(2, RoundingMode.HALF_UP);

        int activeCredits = enrollmentRepository.findByUserId(studentId).stream()
                .filter(e -> "ENROLLED".equalsIgnoreCase(e.getStatus()))
                .mapToInt(e -> e.getCourse().getCredits())
                .sum();

        List<AcademicHold> activeFinancialHolds = holdRepository
                .findByStudentIdAndActiveTrueOrderByPlacedAtDesc(studentId).stream()
                .filter(h -> "FINANCIAL".equalsIgnoreCase(h.getHoldType()))
                .toList();

        boolean hasFinancialHold = !activeFinancialHolds.isEmpty();
        String holdReason = hasFinancialHold ? activeFinancialHolds.get(0).getReason() : null;

        List<TuitionChargeDto> chargeDtos = chargeEntities.stream()
                .map(c -> new TuitionChargeDto(
                        c.getId(),
                        c.getChargeType(),
                        c.getDescription(),
                        c.getCourse() != null ? c.getCourse().getCourseCode() : null,
                        c.getTerm() != null ? c.getTerm().getCode() : null,
                        c.getTerm() != null ? c.getTerm().getName() : null,
                        c.getCredits(),
                        c.getAmount(),
                        c.getCreatedByEmail(),
                        c.getCreatedAt()
                ))
                .toList();

        List<TuitionPaymentDto> paymentDtos = paymentEntities.stream()
                .map(p -> new TuitionPaymentDto(
                        p.getId(),
                        p.getReceiptNumber(),
                        p.getTerm() != null ? p.getTerm().getCode() : null,
                        p.getTerm() != null ? p.getTerm().getName() : null,
                        p.getAmount(),
                        p.getPaymentMethod(),
                        p.getReferenceNumber(),
                        p.getNote(),
                        p.getRecordedByEmail(),
                        p.getPaidAt()
                ))
                .toList();

        return new StudentTuitionStatementDto(
                student.getId(),
                formatUserName(student),
                student.getEmail(),
                TUITION_RATE_PER_CREDIT,
                TERM_REGISTRATION_FEE,
                AUTO_HOLD_THRESHOLD,
                activeCredits,
                totalCharges,
                totalCreditsAndWaivers,
                netAssessed,
                totalPaid,
                currentBalance,
                hasFinancialHold,
                holdReason,
                chargeDtos,
                paymentDtos
        );
    }

    @Transactional(readOnly = true)
    public List<StudentAccountSummaryDto> getBursarLedger(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);

        return userRepository.findAll().stream()
                .filter(u -> u.getRoles().stream()
                        .anyMatch(r -> "ROLE_STUDENT".equalsIgnoreCase(r.getName())))
                .filter(u -> query.isEmpty()
                        || (u.getFullName() != null && u.getFullName().toLowerCase(Locale.ROOT).contains(query))
                        || u.getEmail().toLowerCase(Locale.ROOT).contains(query))
                .map(u -> {
                    StudentTuitionStatementDto stmt = getStudentStatement(u.getId());
                    return new StudentAccountSummaryDto(
                            stmt.studentId(),
                            stmt.studentName(),
                            stmt.studentEmail(),
                            stmt.activeEnrolledCredits(),
                            stmt.netAssessed(),
                            stmt.totalPaid(),
                            stmt.currentBalance(),
                            stmt.hasFinancialHold()
                    );
                })
                .sorted(Comparator
                        .comparing(StudentAccountSummaryDto::currentBalance).reversed()
                        .thenComparing(StudentAccountSummaryDto::studentName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional
    public String exportBursarLedgerCsv() {
        List<StudentAccountSummaryDto> rows = getBursarLedger(null);
        StringBuilder csv = new StringBuilder();
        csv.append("studentId,studentName,studentEmail,activeCredits,netAssessed,totalPaid,currentBalance,financialHold\n");

        for (StudentAccountSummaryDto row : rows) {
            csv.append(row.studentId()).append(',')
                    .append(escapeCsv(row.studentName())).append(',')
                    .append(escapeCsv(row.studentEmail())).append(',')
                    .append(row.activeEnrolledCredits()).append(',')
                    .append(row.netAssessed().toPlainString()).append(',')
                    .append(row.totalPaid().toPlainString()).append(',')
                    .append(row.currentBalance().toPlainString()).append(',')
                    .append(row.hasFinancialHold() ? "ACTIVE_HOLD" : "CLEARED")
                    .append('\n');
        }

        auditLogService.log(
                "BURSAR_LEDGER_EXPORTED",
                "TuitionCharge",
                "Exported bursar tuition ledger CSV (" + rows.size() + " student account(s))"
        );

        return csv.toString();
    }

    private void syncAutoFinancialHold(User student, boolean enforceAnyPositiveBalance, String contextNote) {
        BigDecimal balance = computeCurrentBalance(student.getId());
        BigDecimal triggerLimit = enforceAnyPositiveBalance ? BigDecimal.ZERO : AUTO_HOLD_THRESHOLD;

        List<AcademicHold> activeFinancialHolds = holdRepository
                .findByStudentIdAndActiveTrueOrderByPlacedAtDesc(student.getId()).stream()
                .filter(h -> "FINANCIAL".equalsIgnoreCase(h.getHoldType()))
                .toList();

        if (balance.compareTo(triggerLimit) > 0) {
            if (activeFinancialHolds.isEmpty()) {
                AcademicHold hold = new AcademicHold();
                hold.setStudent(student);
                hold.setHoldType("FINANCIAL");
                hold.setReason("Unpaid tuition balance of $" + balance.toPlainString()
                        + (enforceAnyPositiveBalance ? "" : " exceeds $" + AUTO_HOLD_THRESHOLD.toPlainString() + " threshold"));
                hold.setActive(true);
                hold.setPlacedByEmail(BURSAR_SYSTEM_ACTOR);
                hold.setPlacedAt(LocalDateTime.now());
                holdRepository.save(hold);

                auditLogService.log(
                        "FINANCIAL_HOLD_AUTO_PLACED",
                        "AcademicHold",
                        "Auto-placed FINANCIAL hold on " + student.getEmail()
                                + " (balance $" + balance.toPlainString() + ")"
                );

                notificationService.createNotification(
                        student,
                        "Financial Hold Placed",
                        "A financial hold was automatically placed due to an unpaid balance of $"
                                + balance.toPlainString() + ". Submit payment to restore registration privileges.",
                        "HOLD_ALERT"
                );
            }
        } else if (!activeFinancialHolds.isEmpty()) {
            for (AcademicHold hold : activeFinancialHolds) {
                boolean isAutoHold = BURSAR_SYSTEM_ACTOR.equalsIgnoreCase(hold.getPlacedByEmail());
                boolean isZeroBalance = balance.compareTo(BigDecimal.ZERO) <= 0;
                if (isAutoHold || isZeroBalance) {
                    hold.setActive(false);
                    hold.setResolvedByEmail(BURSAR_SYSTEM_ACTOR);
                    hold.setResolvedAt(LocalDateTime.now());
                    hold.setResolutionNote(contextNote + " (balance $" + balance.toPlainString() + ")");
                    holdRepository.save(hold);

                    auditLogService.log(
                            "FINANCIAL_HOLD_AUTO_LIFTED",
                            "AcademicHold",
                            "Auto-lifted FINANCIAL hold #" + hold.getId() + " for " + student.getEmail()
                                    + " (balance $" + balance.toPlainString() + ")"
                    );

                    notificationService.createNotification(
                            student,
                            "Financial Hold Automatically Cleared",
                            "Your financial hold has been lifted (" + contextNote + ").",
                            "HOLD_ALERT"
                    );
                }
            }
        }
    }

    private BigDecimal computeCurrentBalance(Long studentId) {
        BigDecimal netCharges = chargeRepository.findByStudentIdOrderByCreatedAtDesc(studentId).stream()
                .map(TuitionCharge::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalPaid = paymentRepository.findByStudentIdOrderByPaidAtDesc(studentId).stream()
                .map(TuitionPayment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return netCharges.subtract(totalPaid).setScale(2, RoundingMode.HALF_UP);
    }

    private String generateUniqueReceiptNumber() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        int year = LocalDate.now().getYear();
        String code;
        do {
            StringBuilder suffix = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                suffix.append(chars.charAt(SECURE_RANDOM.nextInt(chars.length())));
            }
            code = "RCP-" + year + "-" + suffix;
        } while (paymentRepository.findByReceiptNumberIgnoreCase(code).isPresent());
        return code;
    }

    private String formatUserName(User user) {
        if (user == null) return "Student";
        return (user.getFullName() != null && !user.getFullName().isBlank())
                ? user.getFullName()
                : user.getEmail();
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        boolean needsQuotes = value.contains(",")
                || value.contains("\"")
                || value.contains("\n")
                || value.contains("\r");
        String escaped = value.replace("\"", "\"\"");
        return needsQuotes ? "\"" + escaped + "\"" : escaped;
    }
}