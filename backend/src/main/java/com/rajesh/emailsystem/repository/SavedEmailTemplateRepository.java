package com.rajesh.emailsystem.repository;

import com.rajesh.emailsystem.model.SavedEmailTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SavedEmailTemplateRepository extends JpaRepository<SavedEmailTemplate, Long> {

    List<SavedEmailTemplate> findByUserIdOrderByIsDefaultDescUpdatedAtDesc(Long userId);

    Optional<SavedEmailTemplate> findByIdAndUserId(Long id, Long userId);

    void deleteByUserId(Long userId);
}
