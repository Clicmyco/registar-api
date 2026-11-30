package com.hsis.registrarapi.repository;

import com.hsis.registrarapi.entity.TranscriptVerification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TranscriptVerificationRepository extends JpaRepository<TranscriptVerification, Long> {
    Optional<TranscriptVerification> findByVerificationCodeIgnoreCase(String verificationCode);
    Optional<TranscriptVerification> findTopByStudentIdAndSnapshotHashOrderByIssuedAtDesc(
            Long studentId,
            String snapshotHash
    );
}