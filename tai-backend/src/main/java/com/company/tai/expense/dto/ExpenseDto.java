package com.company.tai.expense.dto;

import com.company.tai.expense.entity.ExpenseStatus;
import com.company.tai.sales.entity.SalePaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record ExpenseDto(
        Long id,
        String expenseNumber,
        LocalDate expenseDate,
        Long categoryId,
        String categoryCode,
        String categoryName,
        String description,
        String payee,
        String reference,
        BigDecimal amount,
        BigDecimal vatAmount,
        BigDecimal netAmount,
        SalePaymentMethod paidMethod,
        Long paidAccountId,
        String paidAccountLabel,
        String notes,
        Long journalEntryId,
        Long recurringExpenseId,
        LocalDate dueDate,
        ExpenseStatus status,
        String voidReason,
        Instant voidedAt,
        String voidedByName,
        String createdByName,
        Instant createdAt,
        Long createdById,
        // How many receipts (photos/PDFs) are attached.
        long receiptCount
) {}
