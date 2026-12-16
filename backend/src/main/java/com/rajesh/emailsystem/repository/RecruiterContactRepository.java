package com.rajesh.emailsystem.repository;

import com.rajesh.emailsystem.model.ContactStatus;
import com.rajesh.emailsystem.model.RecruiterContact;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RecruiterContactRepository extends JpaRepository<RecruiterContact, Long> {

    Optional<RecruiterContact> findByUserIdAndEmailIgnoreCase(Long userId, String email);

    boolean existsByUserIdAndEmailIgnoreCase(Long userId, String email);

    Optional<RecruiterContact> findByIdAndUserId(Long id, Long userId);

    List<RecruiterContact> findByUserIdAndIdIn(Long userId, List<Long> ids);

    List<RecruiterContact> findByUserIdAndStatusOrderByIdAsc(Long userId, ContactStatus status);

    List<RecruiterContact> findByUserIdOrderByIdDesc(Long userId);

    List<RecruiterContact> findByUserId(Long userId);

    List<RecruiterContact> findByUserIsNull();

    long countByUserId(Long userId);

    long countByUserIdAndStatus(Long userId, ContactStatus status);

    long countByUserIdAndStatusAndLastSentAtLessThanEqual(Long userId, ContactStatus status, Instant cutoff);

    void deleteByUserId(Long userId);
}
