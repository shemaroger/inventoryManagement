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

    private static final String CAN_VIEW = "hasAnyAuthority('EXPENSE_VIEW','EXPENSE_RECORD')";

    private final ExpenseService expenseService;
    private final com.company.tai.expense.service.ExpenseAttachmentService attachmentService;

    @GetMapping
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<Page<ExpenseDto>> search(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) SalePaymentMethod method,
            @RequestParam(required = false) ExpenseStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long recordedById,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(expenseService.search(from, to, categoryId, method, status, q, recordedById,
                PageRequest.of(page, Math.min(size, 200))));
    }

    @GetMapping("/report")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<ExpenseReportDto> report(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) SalePaymentMethod method,
            @RequestParam(required = false) Long recordedById) {
        return ApiResponse.ok(expenseService.report(from, to, categoryId, method, recordedById));
    }

    @GetMapping("/suggestions")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<ExpenseSuggestionsDto> suggestions() {
        return ApiResponse.ok(expenseService.suggestions());
    }

    @GetMapping("/recorders")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<List<ExpenseRecorderDto>> recorders() {
        return ApiResponse.ok(expenseService.recorders());
    }

    // ---------- receipts ----------

    @GetMapping("/{id}/attachments")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<List<ExpenseAttachmentDto>> attachments(@PathVariable Long id) {
        return ApiResponse.ok(attachmentService.list(id));
    }

    @PostMapping(value = "/{id}/attachments", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('EXPENSE_RECORD')")
    public ApiResponse<List<ExpenseAttachmentDto>> upload(@PathVariable Long id,
                                                          @RequestParam("files") List<org.springframework.web.multipart.MultipartFile> files) {
        List<ExpenseAttachmentDto> saved = attachmentService.upload(id, files);
        return ApiResponse.ok(saved.size() == 1 ? "Receipt attached" : saved.size() + " receipts attached", saved);
    }

    @GetMapping("/{id}/attachments/{attachmentId}")
    @PreAuthorize(CAN_VIEW)
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> download(
            @PathVariable Long id, @PathVariable Long attachmentId) {
        var file = attachmentService.load(id, attachmentId);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(file.contentType()))
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        org.springframework.http.ContentDisposition.inline().filename(file.fileName(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(file.resource());
    }

    @DeleteMapping("/{id}/attachments/{attachmentId}")
    @PreAuthorize("hasAuthority('EXPENSE_RECORD')")
    public ApiResponse<Void> deleteAttachment(@PathVariable Long id, @PathVariable Long attachmentId) {
        attachmentService.delete(id, attachmentId);
        return ApiResponse.ok("Receipt removed", null);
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
    @PreAuthorize("hasAuthority('EXPENSE_RECORD')")
    public ApiResponse<ExpenseDto> create(@Valid @RequestBody CreateExpenseRequest request) {
        return ApiResponse.ok("Expense recorded", expenseService.create(request));
    }

    @PostMapping("/{id}/void")
    @PreAuthorize("hasAuthority('EXPENSE_RECORD')")
    public ApiResponse<ExpenseDto> voidExpense(@PathVariable Long id, @Valid @RequestBody VoidExpenseRequest request) {
        return ApiResponse.ok("Expense voided", expenseService.voidExpense(id, request));
    }
}
