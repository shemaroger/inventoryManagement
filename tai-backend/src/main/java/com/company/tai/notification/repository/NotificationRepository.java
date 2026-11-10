package com.company.tai.notification.repository;

import com.company.tai.notification.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    @Query("SELECT n FROM Notification n WHERE n.user.id = :userId AND (:unreadOnly = false OR n.readAt IS NULL) ORDER BY n.createdAt DESC, n.id DESC")
    Page<Notification> findForUser(@Param("userId") Long userId, @Param("unreadOnly") boolean unreadOnly, Pageable pageable);

    long countByUserIdAndReadAtIsNull(Long userId);

    Optional<Notification> findByIdAndUserId(Long id, Long userId);

    @Query("SELECT MAX(n.id) FROM Notification n WHERE n.user.id = :userId")
    Long findLatestIdForUser(@Param("userId") Long userId);

    @Modifying
    @Transactional
    @Query("UPDATE Notification n SET n.readAt = :now WHERE n.user.id = :userId AND n.readAt IS NULL")
    int markAllRead(@Param("userId") Long userId, @Param("now") Instant now);

    @Modifying
    @Transactional
    @Query("UPDATE Notification n SET n.emailedAt = :now WHERE n.id = :id")
    void markEmailed(@Param("id") Long id, @Param("now") Instant now);
}
