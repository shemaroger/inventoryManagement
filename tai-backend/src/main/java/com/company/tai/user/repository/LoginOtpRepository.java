package com.company.tai.user.repository;

import com.company.tai.user.entity.LoginOtp;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface LoginOtpRepository extends JpaRepository<LoginOtp, Long> {
    Optional<LoginOtp> findByChallengeToken(String challengeToken);

    long countByUserIdAndCreatedAtAfter(Long userId, Instant since);

    Optional<LoginOtp> findTopByUserIdOrderByCreatedAtDesc(Long userId);

    // Issuing a new code kills every earlier unused one for the user, so only the latest code works.
    @Modifying
    @Query("UPDATE LoginOtp o SET o.expiresAt = :now WHERE o.user.id = :userId AND o.consumedAt IS NULL AND o.expiresAt > :now")
    int expireActiveForUser(@Param("userId") Long userId, @Param("now") Instant now);
}
