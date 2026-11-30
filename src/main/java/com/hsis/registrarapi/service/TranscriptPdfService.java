package com.hsis.registrarapi.service;

import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.UserRepository;
import com.lowagie.text.*;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import com.hsis.registrarapi.dto.*;
@Service
public class TranscriptPdfService {

    private final UserRepository userRepository;
    private final EnrollmentService enrollmentService;
    private final EmailService emailService;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;

    public TranscriptPdfService(
            UserRepository userRepository,
            EnrollmentService enrollmentService,
            EmailService emailService,
            AuditLogService auditLogService,
            NotificationService notificationService) {
        this.userRepository = userRepository;
        this.enrollmentService = enrollmentService;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
        this.notificationService = notificationService;
    }

    public byte[] generateTranscriptPdfForEmail(String email) {
        User student = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("Student account not found."));
        TranscriptDto transcript = enrollmentService.getStudentTranscriptByUserId(student.getId());
        return buildPdfBytes(transcript);
    }

    public byte[] generateTranscriptPdfForStudentId(Long studentId) {
        TranscriptDto transcript = enrollmentService.getStudentTranscriptByUserId(studentId);
        return buildPdfBytes(transcript);
    }
    
    public byte[] generateDiplomaPdfForEmail(String email) {
        User student = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("Student account not found."));
        return generateDiplomaPdfForStudentId(student.getId());
    }

    public byte[] generateDiplomaPdfForStudentId(Long studentId) {
        TranscriptDto transcript = enrollmentService.getStudentTranscriptByUserId(studentId);
        if (transcript.conferredProgramName() == null || transcript.conferredAt() == null) {
            throw new RuntimeException(
                    "Official diploma certificate is only available after degree conferral."
            );
        }
        return buildDiplomaBytes(transcript);
    }

    public TranscriptDispatchResponseDto dispatchTranscriptForEmail(
            String studentEmail,
            TranscriptDispatchRequestDto request) {
        User student = userRepository.findByEmail(studentEmail)
                .orElseThrow(() -> new RuntimeException("Student account not found."));
        return executeDispatch(student, request, student.getEmail());
    }

    public TranscriptDispatchResponseDto dispatchTranscriptForStudentId(
            Long studentId,
            TranscriptDispatchRequestDto request,
            String staffEmail) {
        User student = userRepository.findById(studentId)
                .orElseThrow(() -> new RuntimeException("Student account not found."));
        return executeDispatch(student, request, staffEmail);
    }

    private TranscriptDispatchResponseDto executeDispatch(
            User student,
            TranscriptDispatchRequestDto request,
            String dispatchedBy) {
        TranscriptDto transcript = enrollmentService.getStudentTranscriptByUserId(student.getId());
        byte[] pdfBytes = buildPdfBytes(transcript);

        String recipientName = request.recipientName().trim();
        String recipientEmail = request.recipientEmail().trim();
        String organization = (request.organizationName() != null && !request.organizationName().isBlank())
                ? request.organizationName().trim()
                : null;

        String deliveryMode = emailService.sendOfficialTranscriptEmail(
                recipientEmail,
                recipientName,
                organization,
                request.purposeNote(),
                transcript,
                pdfBytes
        );

        String studentDisplayName = (student.getFullName() != null && !student.getFullName().isBlank())
                ? student.getFullName()
                : student.getEmail();

        auditLogService.log(
                "TRANSCRIPT_EMAILED",
                "TranscriptVerification",
                "Dispatched official transcript (" + transcript.verificationCode() + ") for "
                        + student.getEmail() + " to " + recipientName + " <" + recipientEmail + ">"
                        + (organization != null ? " [" + organization + "]" : "")
                        + " by " + dispatchedBy
        );

        notificationService.createNotification(
                student,
                "Official Transcript Dispatched",
                "Your official transcript (Code: " + transcript.verificationCode()
                        + ") was emailed to " + recipientName + " (" + recipientEmail + ")"
                        + (organization != null ? " at " + organization : "") + ".",
                "TRANSCRIPT_DISPATCH"
        );

        return new TranscriptDispatchResponseDto(
                studentDisplayName,
                student.getEmail(),
                recipientName,
                recipientEmail,
                organization,
                transcript.verificationCode(),
                dispatchedBy,
                LocalDateTime.now(),
                deliveryMode
        );
    }

    private byte[] buildPdfBytes(TranscriptDto transcript) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 36, 36, 40, 40);
            PdfWriter.getInstance(document, out);
            document.open();

            // Color Palette
            Color indigoHeader = new Color(30, 41, 59);     // Slate-800
            Color accentIndigo = new Color(67, 56, 202);    // Indigo-700
            Color lightBg = new Color(248, 250, 252);       // Slate-50
            Color borderGray = new Color(203, 213, 225);    // Slate-300
            Color mutedText = new Color(100, 116, 139);     // Slate-500

            // Fonts
            Font uniTitleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, Color.WHITE);
            Font docSubtitleFont = FontFactory.getFont(FontFactory.HELVETICA, 10, new Color(226, 232, 240));
            Font sectionHeadingFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, indigoHeader);
            Font labelFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, mutedText);
            Font valueFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, indigoHeader);
            Font tableHeaderFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
            Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.DARK_GRAY);
            Font cellBoldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, indigoHeader);
            Font footerFont = FontFactory.getFont(FontFactory.HELVETICA_OBLIQUE, 8, mutedText);

            String verificationCode = transcript.verificationCode() != null
                    ? transcript.verificationCode()
                    : "UNVERIFIED";

            // 1. University Header Banner
            PdfPTable bannerTable = new PdfPTable(1);
            bannerTable.setWidthPercentage(100);
            PdfPCell bannerCell = new PdfPCell();
            bannerCell.setBackgroundColor(indigoHeader);
            bannerCell.setPadding(16);
            bannerCell.setBorder(Rectangle.NO_BORDER);

            Paragraph uniName = new Paragraph("HSIS UNIVERSITY — OFFICE OF THE REGISTRAR", uniTitleFont);
            uniName.setSpacingAfter(4);
            bannerCell.addElement(uniName);

            LocalDateTime timestamp = transcript.generatedAt() != null ? transcript.generatedAt() : LocalDateTime.now();
            String issuedDate = timestamp.format(DateTimeFormatter.ofPattern("MMMM dd, yyyy 'at' HH:mm"));
            Paragraph sub = new Paragraph(
                    "OFFICIAL ACADEMIC TRANSCRIPT  |  Issued: " + issuedDate + "  |  Verification ID: " + verificationCode,
                    docSubtitleFont
            );
            bannerCell.addElement(sub);

            bannerTable.addCell(bannerCell);
            bannerTable.setSpacingAfter(16);
            document.add(bannerTable);

            // 2. Student Identity & Academic Standing Summary Box
            PdfPTable infoTable = new PdfPTable(2);
            infoTable.setWidthPercentage(100);
            infoTable.setWidths(new float[]{1.2f, 1f});
            infoTable.setSpacingAfter(16);

            addSummaryCell(
                    infoTable,
                    "STUDENT NAME",
                    transcript.studentName() != null ? transcript.studentName() : "—",
                    labelFont,
                    valueFont,
                    lightBg,
                    borderGray
            );
            addSummaryCell(
                    infoTable,
                    "CUMULATIVE GPA",
                    String.format("%.2f / 4.00", transcript.cumulativeGpa()),
                    labelFont,
                    FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, accentIndigo),
                    lightBg,
                    borderGray
            );

            addSummaryCell(
                    infoTable,
                    "STUDENT EMAIL / ID",
                    transcript.studentEmail() + " (ID #" + transcript.studentId() + ")",
                    labelFont,
                    valueFont,
                    lightBg,
                    borderGray
            );
            addSummaryCell(
                    infoTable,
                    "ACADEMIC STANDING",
                    transcript.academicStanding() != null ? transcript.academicStanding() : "Good Standing",
                    labelFont,
                    valueFont,
                    lightBg,
                    borderGray
            );

            String creditsText = transcript.earnedCredits() + " Earned / " + transcript.attemptedCredits() + " Attempted";
            addSummaryCell(infoTable, "CREDIT HOURS", creditsText, labelFont, valueFont, lightBg, borderGray);

            String qpText = String.format("%.2f", transcript.totalQualityPoints());
            addSummaryCell(infoTable, "TOTAL QUALITY POINTS", qpText, labelFont, valueFont, lightBg, borderGray);

            document.add(infoTable);

            // 2b. Official Conferred Degree Seal (when conferred)
            if (transcript.conferredProgramName() != null) {
                PdfPTable conferralTable = new PdfPTable(1);
                conferralTable.setWidthPercentage(100);
                conferralTable.setSpacingAfter(16);

                PdfPCell sealCell = new PdfPCell();
                sealCell.setBackgroundColor(new Color(236, 253, 245)); // Emerald-50
                sealCell.setBorderColor(new Color(16, 185, 129));      // Emerald-500
                sealCell.setBorderWidth(1.2f);
                sealCell.setPadding(10);

                Font sealHeadingFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, new Color(6, 95, 70));
                Font sealBodyFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, new Color(15, 23, 42));
                Font sealSubFont = FontFactory.getFont(FontFactory.HELVETICA, 9, new Color(51, 65, 85));

                Paragraph sealTitle = new Paragraph("OFFICIAL DEGREE CONFERRED", sealHeadingFont);
                sealTitle.setSpacingAfter(3);
                sealCell.addElement(sealTitle);

                String diplomaHolder = transcript.conferredDiplomaName() != null
                        ? transcript.conferredDiplomaName()
                        : (transcript.studentName() != null ? transcript.studentName() : transcript.studentEmail());
                String conferredDateStr = transcript.conferredAt() != null
                        ? transcript.conferredAt().format(DateTimeFormatter.ofPattern("MMMM dd, yyyy"))
                        : "Official Record";

                Paragraph degreeLine = new Paragraph(
                        transcript.conferredProgramName() + " (" + transcript.conferredProgramCode() + ") — Awarded to " + diplomaHolder,
                        sealBodyFont
                );
                degreeLine.setSpacingAfter(2);
                sealCell.addElement(degreeLine);

                Paragraph dateLine = new Paragraph(
                        "Conferral Date: " + conferredDateStr + "  •  Final Cumulative GPA: "
                                + String.format("%.2f / 4.00", transcript.cumulativeGpa()),
                        sealSubFont
                );
                sealCell.addElement(dateLine);

                conferralTable.addCell(sealCell);
                document.add(conferralTable);
            }

            // 3. Coursework Record Table
            Paragraph recordHeading = new Paragraph("ACADEMIC COURSEWORK RECORD", sectionHeadingFont);
            recordHeading.setSpacingAfter(8);
            document.add(recordHeading);

            PdfPTable courseTable = new PdfPTable(5);
            courseTable.setWidthPercentage(100);
            courseTable.setWidths(new float[]{1.1f, 1.2f, 3.3f, 0.9f, 1.1f});
            courseTable.setHeaderRows(1);

            String[] headers = {"TERM", "COURSE", "COURSE TITLE", "CREDITS", "GRADE"};
            for (int i = 0; i < headers.length; i++) {
                PdfPCell hCell = new PdfPCell(new Phrase(headers[i], tableHeaderFont));
                hCell.setBackgroundColor(accentIndigo);
                hCell.setPadding(8);
                hCell.setBorderColor(accentIndigo);
                hCell.setHorizontalAlignment(i >= 3 ? Element.ALIGN_CENTER : Element.ALIGN_LEFT);
                courseTable.addCell(hCell);
            }

            if (transcript.records() == null || transcript.records().isEmpty()) {
                PdfPCell emptyCell = new PdfPCell(
                        new Phrase("No enrolled or graded coursework on record for this student.", cellFont)
                );
                emptyCell.setColspan(5);
                emptyCell.setPadding(14);
                emptyCell.setHorizontalAlignment(Element.ALIGN_CENTER);
                emptyCell.setBorderColor(borderGray);
                courseTable.addCell(emptyCell);
            } else {
                boolean alternate = false;
                for (EnrollmentResponseDto rec : transcript.records()) {
                    Color rowBg = alternate ? lightBg : Color.WHITE;
                    alternate = !alternate;

                    addCourseCell(courseTable, rec.getTermCode() != null ? rec.getTermCode() : "—", cellFont, rowBg, borderGray, Element.ALIGN_LEFT);
                    addCourseCell(courseTable, rec.getCourseCode() != null ? rec.getCourseCode() : "—", cellBoldFont, rowBg, borderGray, Element.ALIGN_LEFT);
                    addCourseCell(courseTable, rec.getCourseTitle() != null ? rec.getCourseTitle() : "—", cellFont, rowBg, borderGray, Element.ALIGN_LEFT);
                    addCourseCell(courseTable, String.valueOf(rec.getCredits()), cellFont, rowBg, borderGray, Element.ALIGN_CENTER);

                    String gradeDisplay = (rec.getGrade() != null && !rec.getGrade().isBlank())
                            ? rec.getGrade()
                            : "In Progress";
                    addCourseCell(courseTable, gradeDisplay, cellBoldFont, rowBg, borderGray, Element.ALIGN_CENTER);
                }
            }

            courseTable.setSpacingAfter(20);
            document.add(courseTable);

            // 4. Official Verification Footer
            Paragraph footer = new Paragraph(
                    "END OF OFFICIAL TRANSCRIPT  •  Verification Code: " + verificationCode
                            + "  •  Validate authenticity via the HSIS Registrar Transcript Verifier.",
                    footerFont
            );
            footer.setAlignment(Element.ALIGN_CENTER);
            document.add(footer);

            document.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate official PDF transcript: " + e.getMessage(), e);
        }
    }

    
    private byte[] buildDiplomaBytes(TranscriptDto transcript) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4.rotate(), 48, 48, 44, 44);
            PdfWriter.getInstance(document, out);
            document.open();

            Color navyPrimary = new Color(30, 41, 59);
            Color goldAccent = new Color(180, 130, 40);
            Color emeraldBadge = new Color(6, 95, 70);
            Color mutedGray = new Color(100, 116, 139);

            PdfPTable outerFrame = new PdfPTable(1);
            outerFrame.setWidthPercentage(100);

            PdfPCell frameCell = new PdfPCell();
            frameCell.setBorderColor(goldAccent);
            frameCell.setBorderWidth(2.5f);
            frameCell.setPadding(28);
            frameCell.setHorizontalAlignment(Element.ALIGN_CENTER);

            Paragraph uniHeader = new Paragraph(
                    "HSIS UNIVERSITY",
                    FontFactory.getFont(FontFactory.TIMES_BOLD, 24, navyPrimary)
            );
            uniHeader.setAlignment(Element.ALIGN_CENTER);
            uniHeader.setSpacingAfter(4);
            frameCell.addElement(uniHeader);

            Paragraph officeSub = new Paragraph(
                    "OFFICE OF THE REGISTRAR  •  CERTIFICATE OF DEGREE CONFERRAL",
                    FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, goldAccent)
            );
            officeSub.setAlignment(Element.ALIGN_CENTER);
            officeSub.setSpacingAfter(22);
            frameCell.addElement(officeSub);

            Paragraph preamble = new Paragraph(
                    "Be it known that upon the recommendation of the Faculty and by authority of the Board of Trustees,",
                    FontFactory.getFont(FontFactory.TIMES_ITALIC, 13, mutedGray)
            );
            preamble.setAlignment(Element.ALIGN_CENTER);
            preamble.setSpacingAfter(16);
            frameCell.addElement(preamble);

            String diplomaName = transcript.conferredDiplomaName() != null
                    ? transcript.conferredDiplomaName()
                    : transcript.studentName();
            Paragraph recipientPara = new Paragraph(
                    diplomaName,
                    FontFactory.getFont(FontFactory.TIMES_BOLD, 26, navyPrimary)
            );
            recipientPara.setAlignment(Element.ALIGN_CENTER);
            recipientPara.setSpacingAfter(14);
            frameCell.addElement(recipientPara);

            Paragraph bodyText = new Paragraph(
                    "having satisfactorily completed all prescribed courses of study and graduation requirements, has been admitted to the degree of",
                    FontFactory.getFont(FontFactory.TIMES_ROMAN, 13, Color.DARK_GRAY)
            );
            bodyText.setAlignment(Element.ALIGN_CENTER);
            bodyText.setSpacingAfter(14);
            frameCell.addElement(bodyText);

            Paragraph degreePara = new Paragraph(
                    transcript.conferredProgramName() + " (" + transcript.conferredProgramCode() + ")",
                    FontFactory.getFont(FontFactory.TIMES_BOLD, 20, emeraldBadge)
            );
            degreePara.setAlignment(Element.ALIGN_CENTER);
            degreePara.setSpacingAfter(8);
            frameCell.addElement(degreePara);

            String honorsLine = "Dean's List".equalsIgnoreCase(transcript.academicStanding())
                    ? "Conferred with Academic Honors (Dean's List • GPA " + String.format("%.2f", transcript.cumulativeGpa()) + ")"
                    : "Cumulative GPA: " + String.format("%.2f / 4.00", transcript.cumulativeGpa())
                            + "  •  Earned Credits: " + transcript.earnedCredits();
            Paragraph honorsPara = new Paragraph(
                    honorsLine,
                    FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, mutedGray)
            );
            honorsPara.setAlignment(Element.ALIGN_CENTER);
            honorsPara.setSpacingAfter(20);
            frameCell.addElement(honorsPara);

            String conferredDate = transcript.conferredAt().format(DateTimeFormatter.ofPattern("MMMM dd, yyyy"));
            Paragraph datePara = new Paragraph(
                    "Conferred on " + conferredDate,
                    FontFactory.getFont(FontFactory.TIMES_ITALIC, 13, navyPrimary)
            );
            datePara.setAlignment(Element.ALIGN_CENTER);
            datePara.setSpacingAfter(28);
            frameCell.addElement(datePara);

            PdfPTable sigTable = new PdfPTable(2);
            sigTable.setWidthPercentage(80);
            sigTable.setHorizontalAlignment(Element.ALIGN_CENTER);
            sigTable.setSpacingAfter(16);

            PdfPCell leftSig = new PdfPCell(new Phrase(
                    "_____________________________\nUniversity Registrar",
                    FontFactory.getFont(FontFactory.HELVETICA, 10, navyPrimary)
            ));
            leftSig.setBorder(Rectangle.NO_BORDER);
            leftSig.setHorizontalAlignment(Element.ALIGN_CENTER);
            sigTable.addCell(leftSig);

            PdfPCell rightSig = new PdfPCell(new Phrase(
                    "_____________________________\nDean of Academic Affairs",
                    FontFactory.getFont(FontFactory.HELVETICA, 10, navyPrimary)
            ));
            rightSig.setBorder(Rectangle.NO_BORDER);
            rightSig.setHorizontalAlignment(Element.ALIGN_CENTER);
            sigTable.addCell(rightSig);

            frameCell.addElement(sigTable);

            String verificationCode = transcript.verificationCode() != null
                    ? transcript.verificationCode()
                    : "UNVERIFIED";
            Paragraph verifyFooter = new Paragraph(
                    "Official Verification Code: " + verificationCode
                            + "  •  Verify authenticity via the HSIS University Registrar Transcript Verifier",
                    FontFactory.getFont(FontFactory.HELVETICA_OBLIQUE, 8, mutedGray)
            );
            verifyFooter.setAlignment(Element.ALIGN_CENTER);
            frameCell.addElement(verifyFooter);

            outerFrame.addCell(frameCell);
            document.add(outerFrame);

            document.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate diploma PDF certificate: " + e.getMessage(), e);
        }
    }


    private void addSummaryCell(
            PdfPTable table,
            String label,
            String value,
            Font labelFont,
            Font valueFont,
            Color bg,
            Color border) {
        PdfPCell cell = new PdfPCell();
        cell.setBackgroundColor(bg);
        cell.setBorderColor(border);
        cell.setPadding(8);

        Paragraph pLabel = new Paragraph(label, labelFont);
        pLabel.setSpacingAfter(2);
        cell.addElement(pLabel);

        Paragraph pVal = new Paragraph(value, valueFont);
        cell.addElement(pVal);

        table.addCell(cell);
    }

    private void addCourseCell(
            PdfPTable table,
            String text,
            Font font,
            Color bg,
            Color border,
            int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(bg);
        cell.setBorderColor(border);
        cell.setPadding(7);
        cell.setHorizontalAlignment(alignment);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        table.addCell(cell);
    }
}