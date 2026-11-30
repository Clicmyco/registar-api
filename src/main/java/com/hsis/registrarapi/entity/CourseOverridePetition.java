package com.hsis.registrarapi.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "course_override_petitions")
public class CourseOverridePetition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    private User student;

    // PREREQUISITE_WAIVER or CREDIT_OVERLOAD
    @Column(nullable = false, length = 30)
    private String petitionType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id")
    private Course course;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "term_id")
    private AcademicTerm term;

    // Used when petitionType = CREDIT_OVERLOAD (e.g., 21 or 22 credits)
    private Integer requestedMaxCredits;

    @Column(nullable = false, length = 600)
    private String studentJustification;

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

    public User getStudent() { return student; }
    public void setStudent(User student) { this.student = student; }

    public String getPetitionType() { return petitionType; }
    public void setPetitionType(String petitionType) { this.petitionType = petitionType; }

    public Course getCourse() { return course; }
    public void setCourse(Course course) { this.course = course; }

    public AcademicTerm getTerm() { return term; }
    public void setTerm(AcademicTerm term) { this.term = term; }

    public Integer getRequestedMaxCredits() { return requestedMaxCredits; }
    public void setRequestedMaxCredits(Integer requestedMaxCredits) { this.requestedMaxCredits = requestedMaxCredits; }

    public String getStudentJustification() { return studentJustification; }
    public void setStudentJustification(String studentJustification) { this.studentJustification = studentJustification; }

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