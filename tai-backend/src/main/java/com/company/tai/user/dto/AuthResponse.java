package com.company.tai.user.dto;

import java.util.Set;

public record AuthResponse(
        String accessToken,
        String tokenType,
        Long userId,
        String fullName,
        String email,
        Set<String> roles,
        // Union of the permissions granted by all the user's roles — what the frontend uses to
        // decide which screens and actions to show (the backend enforces the same codes).
        Set<String> permissions
) {
    public static AuthResponse of(String accessToken, Long userId, String fullName, String email, Set<String> roles, Set<String> permissions) {
        return new AuthResponse(accessToken, "Bearer", userId, fullName, email, roles, permissions);
    }
}
