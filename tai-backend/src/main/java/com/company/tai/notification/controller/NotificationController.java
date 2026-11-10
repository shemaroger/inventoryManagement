package com.company.tai.notification.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.notification.dto.NotificationDto;
import com.company.tai.notification.service.NotificationService;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

// Every signed-in user can read and dismiss their own notifications — and only their own.
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final UserRepository userRepository;

    @GetMapping
    public ApiResponse<Page<NotificationDto>> list(Authentication auth,
                                                   @RequestParam(defaultValue = "false") boolean unreadOnly,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(notificationService.list(me(auth), unreadOnly, PageRequest.of(page, Math.min(size, 100))));
    }

    @GetMapping("/summary")
    public ApiResponse<Map<String, Object>> summary(Authentication auth) {
        return ApiResponse.ok(notificationService.summary(me(auth)));
    }

    @PatchMapping("/{id}/read")
    public ApiResponse<NotificationDto> markRead(Authentication auth, @PathVariable Long id) {
        return ApiResponse.ok(notificationService.markRead(me(auth), id));
    }

    @PostMapping("/read-all")
    public ApiResponse<Map<String, Object>> markAllRead(Authentication auth) {
        return ApiResponse.ok(Map.of("updated", notificationService.markAllRead(me(auth))));
    }

    private User me(Authentication auth) {
        return userRepository.findByEmail(auth.getName()).orElseThrow();
    }
}
