package com.company.tai.watchdog.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.watchdog.dto.AlertDto;
import com.company.tai.watchdog.dto.DismissAlertRequest;
import com.company.tai.watchdog.dto.HealthSummaryDto;
import com.company.tai.watchdog.service.AccountingWatchdogService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/accounting-health")
@RequiredArgsConstructor
public class AccountingHealthController {

    private final AccountingWatchdogService watchdog;

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
    public ApiResponse<HealthSummaryDto> summary() {
        return ApiResponse.ok(watchdog.summary());
    }

    @GetMapping("/alerts")
    @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
    public ApiResponse<List<AlertDto>> open() {
        return ApiResponse.ok(watchdog.open());
    }

    @GetMapping("/alerts/history")
    @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
    public ApiResponse<Page<AlertDto>> history(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(watchdog.history(PageRequest.of(page, Math.min(size, 100))));
    }

    // Read-only checks, so anyone who can see the books may run them.
    @PostMapping("/run")
    @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
    public ApiResponse<HealthSummaryDto> run() {
        return ApiResponse.ok("Checks finished", watchdog.run("MANUAL"));
    }

    @PostMapping("/alerts/{id}/dismiss")
    @PreAuthorize("hasAuthority('JOURNAL_POST')")
    public ApiResponse<AlertDto> dismiss(@PathVariable Long id, @Valid @RequestBody DismissAlertRequest request) {
        return ApiResponse.ok("Alert dismissed", watchdog.dismiss(id, request.reason()));
    }

    @PostMapping("/alerts/{id}/reopen")
    @PreAuthorize("hasAuthority('JOURNAL_POST')")
    public ApiResponse<AlertDto> reopen(@PathVariable Long id) {
        return ApiResponse.ok("Alert reopened", watchdog.reopen(id));
    }
}
