package com.company.tai.expense.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.expense.dto.*;
import com.company.tai.expense.entity.ExpenseStatus;
import com.company.tai.expense.service.ExpenseService;
import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/expenses")
@RequiredArgsConstructor
public class ExpenseController {

    private static final String CAN_VIEW = "hasAnyAuthority('ACCOUNTING_VIEW','CASH_MANAGE')";

    private final ExpenseService expenseService;

    @GetMapping
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<Page<ExpenseDto>> search(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) SalePaymentMethod method,
            @RequestParam(required = false) ExpenseStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(expenseService.search(from, to, categoryId, method, status, q,
                PageRequest.of(page, Math.min(size, 200))));
    }

    @GetMapping("/summary")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<ExpenseSummaryDto> summary(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(expenseService.summary(from, to));
    }

    @GetMapping("/categories")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<List<ExpenseCategoryDto>> categories() {
        return ApiResponse.ok(expenseService.categories());
    }

    @GetMapping("/{id}")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<ExpenseDto> get(@PathVariable Long id) {
        return ApiResponse.ok(expenseService.getById(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('CASH_MANAGE')")
    public ApiResponse<ExpenseDto> create(@Valid @RequestBody CreateExpenseRequest request) {
        return ApiResponse.ok("Expense recorded", expenseService.create(request));
    }

    @PostMapping("/{id}/void")
    @PreAuthorize("hasAuthority('CASH_MANAGE')")
    public ApiResponse<ExpenseDto> voidExpense(@PathVariable Long id, @Valid @RequestBody VoidExpenseRequest request) {
        return ApiResponse.ok("Expense voided", expenseService.voidExpense(id, request));
    }
}
