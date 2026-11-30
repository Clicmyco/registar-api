package com.hsis.registrarapi.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "transcript_verifications")
public class TranscriptVerification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "verification_code", nullable = false, unique = true, length = 32)
    private String verificationCode;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Column(name = "student_name", nullable = false)
    private String studentName;

    @Column(name = "student_email", nullable = false)
    private String studentEmail;

    @Column(name = "attempted_credits", nullable = false)
    private int attemptedCredits;

    @Column(name = "earned_credits", nullable = false)
    private int earnedCredits;

    @Column(name = "cumulative_gpa", nullable = false)
    private double cumulativeGpa;

    @Column(name = "academic_standing", nullable = false, length = 80)
    private String academicStanding;

    @Column(name = "course_count", nullable = false)
    private int courseCount;

    @Column(name = "snapshot_hash", nullable = false, length = 64)
    private String snapshotHash;

    @Column(name = "issued_at", nullable = false)
    private LocalDateTime issuedAt;

    public TranscriptVerification() {}

    public TranscriptVerification(
            String verificationCode,
            Long studentId,
            String studentName,
            String studentEmail,
            int attemptedCredits,
            int earnedCredits,
            double cumulativeGpa,
            String academicStanding,
            int courseCount,
            String snapshotHash) {
        this.verificationCode = verificationCode;
        this.studentId = studentId;
        this.studentName = studentName;
        this.studentEmail = studentEmail;
        this.attemptedCredits = attemptedCredits;
        this.earnedCredits = earnedCredits;
        this.cumulativeGpa = cumulativeGpa;
        this.academicStanding = academicStanding;
        this.courseCount = courseCount;
        this.snapshotHash = snapshotHash;
        this.issuedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getVerificationCode() { return verificationCode; }
    public Long getStudentId() { return studentId; }
    public String getStudentName() { return studentName; }
    public String getStudentEmail() { return studentEmail; }
    public int getAttemptedCredits() { return attemptedCredits; }
    public int getEarnedCredits() { return earnedCredits; }
    public double getCumulativeGpa() { return cumulativeGpa; }
    public String getAcademicStanding() { return academicStanding; }
    public int getCourseCount() { return courseCount; }
    public String getSnapshotHash() { return snapshotHash; }
    public LocalDateTime getIssuedAt() { return issuedAt; }
}