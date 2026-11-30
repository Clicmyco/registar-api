package com.hsis.registrarapi.repository;

import com.hsis.registrarapi.entity.HoldClearanceRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HoldClearanceRequestRepository extends JpaRepository<HoldClearanceRequest, Long> {

    boolean existsByHoldIdAndStatus(Long holdId, String status);

    List<HoldClearanceRequest> findByHoldIdAndStatus(Long holdId, String status);

    List<HoldClearanceRequest> findByStudentIdOrderBySubmittedAtDesc(Long studentId);

    List<HoldClearanceRequest> findByStatusOrderBySubmittedAtAsc(String status);

    List<HoldClearanceRequest> findAllByOrderBySubmittedAtDesc();
}