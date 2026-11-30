package com.hsis.registrarapi.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "graduation_petitions")
public class GraduationPetition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    private User student;

    @Column(nullable = false, length = 30)
    private String programCode;

    @Column(nullable = false, length = 120)
    private String programName;

    @Column(nullable = false, length = 150)
    private String diplomaName;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_term_id")
    private AcademicTerm targetTerm;

    @Column(nullable = false)
    private int completedCreditsSnapshot;

    @Column(nullable = false)
    private int requiredCreditsSnapshot;

    @Column(nullable = false)
    private double cumulativeGpaSnapshot;

    @Column(length = 500)
    private String studentNote;

    // PENDING, APPROVED, CONFERRED, REJECTED
    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    @Column(nullable = false)
    private LocalDateTime submittedAt;

    @Column(length = 120)
    private String reviewedByEmail;

    private LocalDateTime reviewedAt;

    @Column(length = 400)
    private String reviewerNote;

    @Column(length = 120)
    private String conferredByEmail;

    private LocalDateTime conferredAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public User getStudent() { return student; }
    public void setStudent(User student) { this.student = student; }

    public String getProgramCode() { return programCode; }
    public void setProgramCode(String programCode) { this.programCode = programCode; }

    public String getProgramName() { return programName; }
    public void setProgramName(String programName) { this.programName = programName; }

    public String getDiplomaName() { return diplomaName; }
    public void setDiplomaName(String diplomaName) { this.diplomaName = diplomaName; }

    public AcademicTerm getTargetTerm() { return targetTerm; }
    public void setTargetTerm(AcademicTerm targetTerm) { this.targetTerm = targetTerm; }

    public int getCompletedCreditsSnapshot() { return completedCreditsSnapshot; }
    public void setCompletedCreditsSnapshot(int completedCreditsSnapshot) { this.completedCreditsSnapshot = completedCreditsSnapshot; }

    public int getRequiredCreditsSnapshot() { return requiredCreditsSnapshot; }
    public void setRequiredCreditsSnapshot(int requiredCreditsSnapshot) { this.requiredCreditsSnapshot = requiredCreditsSnapshot; }

    public double getCumulativeGpaSnapshot() { return cumulativeGpaSnapshot; }
    public void setCumulativeGpaSnapshot(double cumulativeGpaSnapshot) { this.cumulativeGpaSnapshot = cumulativeGpaSnapshot; }

    public String getStudentNote() { return studentNote; }
    public void setStudentNote(String studentNote) { this.studentNote = studentNote; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }

    public String getReviewedByEmail() { return reviewedByEmail; }
    public void setReviewedByEmail(String reviewedByEmail) { this.reviewedByEmail = reviewedByEmail; }

    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }

    public String getReviewerNote() { return reviewerNote; }
    public void setReviewerNote(String reviewerNote) { this.reviewerNote = reviewerNote; }

    public String getConferredByEmail() { return conferredByEmail; }
    public void setConferredByEmail(String conferredByEmail) { this.conferredByEmail = conferredByEmail; }

    public LocalDateTime getConferredAt() { return conferredAt; }
    public void setConferredAt(LocalDateTime conferredAt) { this.conferredAt = conferredAt; }
}