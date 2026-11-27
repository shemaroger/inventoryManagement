package com.company.tai.opening.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.opening.dto.OpeningBalanceDto;
import com.company.tai.opening.dto.OpeningBalanceRequest;
import com.company.tai.opening.dto.OpeningStatusDto;
import com.company.tai.opening.service.OpeningBalanceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/opening-balances")
@RequiredArgsConstructor
public class OpeningBalanceController {

    private final OpeningBalanceService service;

    @GetMapping
    @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
    public ApiResponse<OpeningStatusDto> status() {
        return ApiResponse.ok(service.status());
    }

    @PostMapping
    @PreAuthorize("hasAuthority('JOURNAL_POST')")
    public ApiResponse<OpeningBalanceDto> post(@Valid @RequestBody OpeningBalanceRequest request) {
        return ApiResponse.ok("Opening balances posted", service.post(request));
    }

    @DeleteMapping
    @PreAuthorize("hasAuthority('JOURNAL_POST')")
    public ApiResponse<Void> undo() {
        service.undo();
        return ApiResponse.ok("Opening balances undone", null);
    }
}
