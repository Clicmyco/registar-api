package com.hsis.registrarapi.repository;

import com.hsis.registrarapi.entity.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    List<Notification> findByRecipientIdOrderByCreatedAtDesc(Long userId);
    long countByRecipientIdAndIsReadFalse(Long userId);
    Optional<Notification> findByIdAndRecipientId(Long id, Long userId);
}