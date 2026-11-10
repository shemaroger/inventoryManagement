package com.company.tai.user.dto;

import java.util.Set;

// Self-registration only creates the account. No token: the new user signs in through the normal
// password + emailed-code flow like everyone else.
public record RegisterResponse(
        Long userId,
        String fullName,
        String email,
        Set<String> roles
) {}
