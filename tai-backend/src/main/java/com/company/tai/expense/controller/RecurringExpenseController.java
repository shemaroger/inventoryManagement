package com.company.tai.expense.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.expense.dto.*;
import com.company.tai.expense.service.RecurringExpenseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/recurring-expenses")
@RequiredArgsConstructor
public class RecurringExpenseController {

    private static final String CAN_VIEW = "hasAnyAuthority('EXPENSE_VIEW','EXPENSE_RECORD')";

    private final RecurringExpenseService recurringExpenseService;

    @GetMapping
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<List<RecurringExpenseDto>> list() {
        return ApiResponse.ok(recurringExpenseService.list());
    }

    // What's due up to `through` (default: today), including overdue ones.
    @GetMapping("/due")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<List<DueExpenseDto>> due(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate through) {
        return ApiResponse.ok(recurringExpenseService.due(through != null ? through : LocalDate.now()));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('EXPENSE_RECORD')")
    public ApiResponse<RecurringExpenseDto> create(@Valid @RequestBody RecurringExpenseRequest request) {
        return ApiResponse.ok("Regular expense added", recurringExpenseService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('EXPENSE_RECORD')")
    public ApiResponse<RecurringExpenseDto> update(@PathVariable Long id, @Valid @RequestBody RecurringExpenseRequest request) {
        return ApiResponse.ok("Regular expense updated", recurringExpenseService.update(id, request));
    }

    @PostMapping("/{id}/record")
    @PreAuthorize("hasAuthority('EXPENSE_RECORD')")
    public ApiResponse<ExpenseDto> record(@PathVariable Long id, @Valid @RequestBody RecordOccurrenceRequest request) {
        return ApiResponse.ok("Expense recorded", recurringExpenseService.recordOccurrence(id, request));
    }

    @PostMapping("/{id}/skip")
    @PreAuthorize("hasAuthority('EXPENSE_RECORD')")
    public ApiResponse<Void> skip(@PathVariable Long id, @Valid @RequestBody SkipOccurrenceRequest request) {
        recurringExpenseService.skip(id, request);
        return ApiResponse.ok("Skipped", null);
    }

    @DeleteMapping("/{id}/skip/{dueDate}")
    @PreAuthorize("hasAuthority('EXPENSE_RECORD')")
    public ApiResponse<Void> unskip(@PathVariable Long id, @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDate) {
        recurringExpenseService.unskip(id, dueDate);
        return ApiResponse.ok("Back on the due list", null);
    }
}
