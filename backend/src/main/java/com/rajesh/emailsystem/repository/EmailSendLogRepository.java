package com.rajesh.emailsystem.repository;

import com.rajesh.emailsystem.model.EmailSendLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface EmailSendLogRepository extends JpaRepository<EmailSendLog, Long> {

    List<EmailSendLog> findTop500ByUserIdOrderBySentAtDesc(Long userId);

    Optional<EmailSendLog> findByIdAndUserId(Long id, Long userId);

    List<EmailSendLog> findByUserIsNull();

    long countByUserId(Long userId);

    long countByUserIdAndStatusAndSentAtGreaterThanEqual(Long userId, String status, Instant since);

    void deleteByUserId(Long userId);
}
