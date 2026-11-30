package com.hsis.registrarapi.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "hold_clearance_requests")
public class HoldClearanceRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "hold_id", nullable = false)
    private AcademicHold hold;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    private User student;

    @Column(nullable = false, length = 600)
    private String studentStatement;

    @Column(length = 100)
    private String referenceNumber;

    // PENDING, APPROVED, REJECTED
    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    @Column(nullable = false)
    private LocalDateTime submittedAt;

    @Column(length = 120)
    private String reviewedByEmail;

    private LocalDateTime reviewedAt;

    @Column(length = 400)
    private String reviewerNote;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public AcademicHold getHold() { return hold; }
    public void setHold(AcademicHold hold) { this.hold = hold; }

    public User getStudent() { return student; }
    public void setStudent(User student) { this.student = student; }

    public String getStudentStatement() { return studentStatement; }
    public void setStudentStatement(String studentStatement) { this.studentStatement = studentStatement; }

    public String getReferenceNumber() { return referenceNumber; }
    public void setReferenceNumber(String referenceNumber) { this.referenceNumber = referenceNumber; }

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
}