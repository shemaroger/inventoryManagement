package com.company.tai.accounting.controller;

import com.company.tai.accounting.dto.AccountDto;
import com.company.tai.accounting.dto.AccountRequest;
import com.company.tai.accounting.dto.LedgerResponseDto;
import com.company.tai.accounting.service.AccountService;
import com.company.tai.common.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;

    @GetMapping
    @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
    public ApiResponse<List<AccountDto>> listAll() {
        return ApiResponse.ok(accountService.listAll());
    }

    @GetMapping("/{id}/ledger")
    @PreAuthorize("hasAuthority('ACCOUNTING_VIEW')")
    public ApiResponse<LedgerResponseDto> ledger(
            @PathVariable Long id,
            @RequestParam(required = false) LocalDate startDate,
            @RequestParam(required = false) LocalDate endDate) {
        LocalDate effectiveEnd = endDate != null ? endDate : LocalDate.now();
        return ApiResponse.ok(accountService.getLedger(id, startDate, effectiveEnd));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ACCOUNT_MANAGE')")
    public ApiResponse<AccountDto> create(@Valid @RequestBody AccountRequest request) {
        return ApiResponse.ok("Account created", accountService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('ACCOUNT_MANAGE')")
    public ApiResponse<AccountDto> update(@PathVariable Long id, @Valid @RequestBody AccountRequest request) {
        return ApiResponse.ok("Account updated", accountService.update(id, request));
    }

    @PatchMapping("/{id}/deactivate")
    @PreAuthorize("hasAuthority('ACCOUNT_MANAGE')")
    public ApiResponse<Void> deactivate(@PathVariable Long id) {
        accountService.deactivate(id);
        return ApiResponse.ok("Account deactivated", null);
    }

    @PatchMapping("/ledger-lines/{lineId}/reconcile")
    @PreAuthorize("hasAuthority('CASH_MANAGE')")
    public ApiResponse<Void> reconcile(@PathVariable Long lineId) {
        accountService.setReconciled(lineId, true);
        return ApiResponse.ok("Marked reconciled", null);
    }

    // Ticks (or unticks) many lines at once — e.g. everything on one bank statement.
    @PostMapping("/ledger-lines/reconcile")
    @PreAuthorize("hasAuthority('CASH_MANAGE')")
    public ApiResponse<Integer> reconcileMany(@RequestBody @jakarta.validation.Valid ReconcileLinesRequest request) {
        return ApiResponse.ok("Lines updated", accountService.setReconciled(request.lineIds(), request.reconciled()));
    }

    public record ReconcileLinesRequest(@jakarta.validation.constraints.NotEmpty
                                        @jakarta.validation.constraints.Size(max = 5000) java.util.List<Long> lineIds,
                                        boolean reconciled) {}

    @PatchMapping("/ledger-lines/{lineId}/unreconcile")
    @PreAuthorize("hasAuthority('CASH_MANAGE')")
    public ApiResponse<Void> unreconcile(@PathVariable Long lineId) {
        accountService.setReconciled(lineId, false);
        return ApiResponse.ok("Marked unreconciled", null);
    }
}
