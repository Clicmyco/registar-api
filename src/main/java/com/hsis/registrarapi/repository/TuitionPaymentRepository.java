package com.hsis.registrarapi.repository;

import com.hsis.registrarapi.entity.TuitionPayment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TuitionPaymentRepository extends JpaRepository<TuitionPayment, Long> {
    List<TuitionPayment> findByStudentIdOrderByPaidAtDesc(Long studentId);
    Optional<TuitionPayment> findByReceiptNumberIgnoreCase(String receiptNumber);
}