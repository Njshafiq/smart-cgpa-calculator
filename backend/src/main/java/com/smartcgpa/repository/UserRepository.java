package com.smartcgpa.repository;

import com.smartcgpa.entity.UserEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<UserEntity, UUID> {
    Optional<UserEntity> findByEmail(String email);

    /**
     * Fallback for legacy rows stored before emails were normalized to
     * lowercase+trimmed on write. Callers look up the normalized address
     * exactly first, then fall back to this so existing mixed-case accounts
     * keep working.
     */
    Optional<UserEntity> findByEmailIgnoreCase(String email);

    Optional<UserEntity> findByGoogleSub(String googleSub);
    boolean existsByEmail(String email);
    boolean existsByEmailIgnoreCase(String email);
}
