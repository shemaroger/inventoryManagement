package com.company.tai.user.repository;

import com.company.tai.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    List<User> findByFullNameContainingIgnoreCaseOrEmailContainingIgnoreCase(String fullName, String email);

    // Active users holding at least one of the given permissions through any of their roles —
    // used to address notifications to "whoever can approve" rather than to named people.
    @Query("SELECT DISTINCT u FROM User u JOIN u.roles r JOIN r.permissions p WHERE u.active = true AND p.code IN :codes")
    List<User> findActiveWithAnyPermission(@Param("codes") Collection<String> codes);
}
