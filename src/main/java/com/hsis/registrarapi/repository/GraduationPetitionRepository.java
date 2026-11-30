package com.hsis.registrarapi.repository;

import com.hsis.registrarapi.entity.GraduationPetition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GraduationPetitionRepository extends JpaRepository<GraduationPetition, Long> {

    boolean existsByStudentIdAndProgramCodeIgnoreCaseAndStatusIn(
            Long studentId,
            String programCode,
            List<String> statuses
    );

    List<GraduationPetition> findByStudentIdOrderBySubmittedAtDesc(Long studentId);

    List<GraduationPetition> findByStatusOrderBySubmittedAtAsc(String status);

    List<GraduationPetition> findAllByOrderBySubmittedAtDesc();

    Optional<GraduationPetition> findTopByStudentIdAndStatusOrderByConferredAtDesc(
            Long studentId,
            String status
    );
}