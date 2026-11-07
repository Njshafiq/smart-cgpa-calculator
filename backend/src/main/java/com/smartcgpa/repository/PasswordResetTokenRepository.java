package com.smartcgpa.repository;

import com.smartcgpa.entity.PasswordResetTokenEntity;
import com.smartcgpa.entity.UserEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetTokenEntity, UUID> {
    Optional<PasswordResetTokenEntity> findByToken(String token);

    Optional<PasswordResetTokenEntity> findTopByUserOrderByCreatedAtDesc(UserEntity user);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PasswordResetTokenEntity t WHERE t.user = :user ORDER BY t.createdAt DESC")
    List<PasswordResetTokenEntity> findLatestByUserForUpdate(@Param("user") UserEntity user, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PasswordResetTokenEntity t WHERE t.token = :token")
    List<PasswordResetTokenEntity> findByTokenForUpdate(@Param("token") String token);

    long countByUserAndCreatedAtAfter(UserEntity user, OffsetDateTime after);

    List<PasswordResetTokenEntity> findAllByUserAndUsedFalse(UserEntity user);
}
