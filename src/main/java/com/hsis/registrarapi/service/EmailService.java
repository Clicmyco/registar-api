package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.TranscriptDto;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Service
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${app.mail.enabled:true}")
    private boolean mailEnabled = true;

    // ObjectProvider lets the app start cleanly even if SMTP isn't configured yet
    public EmailService(ObjectProvider<JavaMailSender> mailSenderProvider) {
        this.mailSender = mailSenderProvider.getIfAvailable();
    }

    public void sendPasswordResetCode(String toEmail, String code) {
        if (mailSender != null && mailEnabled) {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(toEmail);
            message.setSubject("HSIS Portal — Password Reset Confirmation Code");
            message.setText(
                "Hello,\n\n" +
                "Your password reset confirmation code is: " + code + "\n\n" +
                "This code will expire in 15 minutes. If you did not request a password reset, you can safely ignore this email."
            );
            mailSender.send(message);
        } else {
            // Dev / test fallback when SMTP delivery is disabled or unconfigured
            System.out.println("==========================================");
            System.out.println("PASSWORD RESET CODE FOR " + toEmail + ": " + code);
            System.out.println("==========================================");
        }
    }

    public String sendOfficialTranscriptEmail(
            String toEmail,
            String recipientName,
            String organizationName,
            String purposeNote,
            TranscriptDto transcript,
            byte[] pdfBytes) {
        String verificationCode = transcript.verificationCode() != null
                ? transcript.verificationCode()
                : "UNVERIFIED";
        String studentName = transcript.studentName() != null && !transcript.studentName().isBlank()
                ? transcript.studentName()
                : transcript.studentEmail();
        String safeOrg = (organizationName != null && !organizationName.isBlank())
                ? organizationName.trim()
                : "External Recipient";
        String attachmentFilename = "Official_Transcript_" + verificationCode.replaceAll("[^A-Za-z0-9-]", "_") + ".pdf";

        if (mailSender != null) {
            try {
                MimeMessage mimeMessage = mailSender.createMimeMessage();
                MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
                helper.setTo(toEmail);
                helper.setSubject("Official Academic Transcript — " + studentName + " (" + verificationCode + ")");

                StringBuilder body = new StringBuilder();
                body.append("Dear ").append(recipientName).append(",\n\n")
                    .append("Please find attached the official academic transcript for ")
                    .append(studentName).append(" (").append(transcript.studentEmail()).append("), ")
                    .append("issued by the HSIS University Office of the Registrar.\n\n")
                    .append("Recipient Organization: ").append(safeOrg).append("\n")
                    .append("Verification Code: ").append(verificationCode).append("\n")
                    .append("Cumulative GPA: ").append(String.format("%.2f / 4.00", transcript.cumulativeGpa())).append("\n")
                    .append("Earned Credits: ").append(transcript.earnedCredits()).append("\n");

                if (purposeNote != null && !purposeNote.isBlank()) {
                    body.append("Applicant / Registrar Note: ").append(purposeNote.trim()).append("\n");
                }

                body.append("\nDocument Authenticity:\n")
                    .append("You may independently verify the integrity and GPA snapshot of this transcript ")
                    .append("using verification code ").append(verificationCode)
                    .append(" on the HSIS University Registrar Transcript Verification Portal.\n\n")
                    .append("Sincerely,\n")
                    .append("Office of the Registrar\n")
                    .append("HSIS University");

                helper.setText(body.toString(), false);
                helper.addAttachment(attachmentFilename, new ByteArrayResource(pdfBytes), "application/pdf");

                if (!mailEnabled) {
                    return "CONSOLE_FALLBACK";
                }

                mailSender.send(mimeMessage);
                return "SMTP";
            } catch (Exception e) {
                throw new RuntimeException("Failed to dispatch official transcript email: " + e.getMessage(), e);
            }
        } else {
            System.out.println("==========================================");
            System.out.println("TRANSCRIPT DISPATCH (DEV CONSOLE FALLBACK)");
            System.out.println("Student: " + studentName + " (" + transcript.studentEmail() + ")");
            System.out.println("Recipient: " + recipientName + " <" + toEmail + "> [" + safeOrg + "]");
            System.out.println("Verification Code: " + verificationCode + " | PDF Bytes: " + pdfBytes.length);
            System.out.println("==========================================");
            return "CONSOLE_FALLBACK";
        }
    }
}