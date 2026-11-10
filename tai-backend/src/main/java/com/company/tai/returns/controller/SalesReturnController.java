package com.company.tai.returns.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.returns.dto.CreateSalesReturnRequest;
import com.company.tai.returns.dto.ReverseSaleRequest;
import com.company.tai.returns.dto.SaleReversalPreviewDto;
import com.company.tai.returns.dto.SalesReturnDto;
import com.company.tai.returns.service.SalesReturnService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class SalesReturnController {

    private final SalesReturnService salesReturnService;

    @GetMapping("/sales-returns")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public ApiResponse<Page<SalesReturnDto>> search(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(salesReturnService.search(search, PageRequest.of(page, size)));
    }

    @GetMapping("/sales-returns/{id}")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public ApiResponse<SalesReturnDto> getById(@PathVariable Long id) {
        return ApiResponse.ok(salesReturnService.getById(id));
    }

    @GetMapping("/sales/{saleId}/returns")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public ApiResponse<List<SalesReturnDto>> listForSale(@PathVariable Long saleId) {
        return ApiResponse.ok(salesReturnService.listForSale(saleId));
    }

    @PostMapping("/sales/{saleId}/returns")
    @PreAuthorize("hasAuthority('RETURN_PROCESS')")
    public ApiResponse<SalesReturnDto> create(@PathVariable Long saleId, @Valid @RequestBody CreateSalesReturnRequest request) {
        SalesReturnDto created = salesReturnService.create(saleId, request);
        return ApiResponse.ok("Customer return " + created.returnNumber() + " recorded", created);
    }

    // Undoing a whole completed sale corrects a mistaken transaction (SALE_REVERSE: salespeople,
    // managers and admins by default — every reversal records who did it and why).
    @GetMapping("/sales/{saleId}/reversal-preview")
    @PreAuthorize("hasAuthority('SALE_REVERSE')")
    public ApiResponse<SaleReversalPreviewDto> previewReversal(@PathVariable Long saleId) {
        return ApiResponse.ok(salesReturnService.previewReversal(saleId));
    }

    @PostMapping("/sales/{saleId}/reverse")
    @PreAuthorize("hasAuthority('SALE_REVERSE')")
    public ApiResponse<SalesReturnDto> reverse(@PathVariable Long saleId, @Valid @RequestBody ReverseSaleRequest request) {
        SalesReturnDto reversal = salesReturnService.reverse(saleId, request);
        return ApiResponse.ok("Sale reversed by credit note " + reversal.returnNumber(), reversal);
    }
}
