package com.company.tai.user.dto;

public record LoginChallengeResponse(
        String challengeToken,
        String maskedEmail,
        int expiresInSeconds,
        // False when the code email couldn't be delivered — the login page tells the user to
        // press Resend rather than wait for an email that isn't coming.
        boolean emailSent,
        String debugCode
) {}
