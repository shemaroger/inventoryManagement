package com.company.tai.sales.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.sales.dto.ConfirmSaleResult;
import com.company.tai.sales.dto.CreateSaleRequest;
import com.company.tai.sales.dto.InvoiceDto;
import com.company.tai.sales.dto.SaleDto;
import com.company.tai.sales.dto.SaleProfitDto;
import com.company.tai.sales.dto.ProfitPreviewRequest;
import com.company.tai.sales.dto.ApprovePricesRequest;
import com.company.tai.sales.entity.SaleStatus;
import com.company.tai.sales.service.InvoiceService;
import com.company.tai.sales.service.SaleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/sales")
@RequiredArgsConstructor
public class SaleController {

    private final SaleService saleService;
    private final InvoiceService invoiceService;

    @GetMapping
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public ApiResponse<Page<SaleDto>> search(
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) SaleStatus status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        Pageable pageable = PageRequest.of(page, size);
        return ApiResponse.ok(saleService.search(customerId, status, search, pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public ApiResponse<SaleDto> getById(@PathVariable Long id) {
        return ApiResponse.ok(saleService.getById(id));
    }

    @GetMapping("/{id}/invoice")
    @PreAuthorize("hasAuthority('SALE_VIEW')")
    public ApiResponse<InvoiceDto> getInvoice(@PathVariable Long id) {
        return ApiResponse.ok(invoiceService.getForSale(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    public ApiResponse<SaleDto> create(@Valid @RequestBody CreateSaleRequest request) {
        return ApiResponse.ok("Quotation created", saleService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    public ApiResponse<SaleDto> update(@PathVariable Long id, @Valid @RequestBody CreateSaleRequest request) {
        return ApiResponse.ok("Sale updated", saleService.update(id, request));
    }

    @PatchMapping("/{id}/confirm")
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    public ApiResponse<ConfirmSaleResult> confirm(@PathVariable Long id) {
        return ApiResponse.ok("Sale confirmed", saleService.confirm(id));
    }

    @PatchMapping("/{id}/complete")
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    public ApiResponse<SaleDto> complete(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean override) {
        return ApiResponse.ok("Sale completed", saleService.complete(id, override));
    }

    // Expected profit for lines still being typed; nothing is saved.
    @PostMapping("/profit-preview")
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    public ApiResponse<SaleProfitDto> profitPreview(@Valid @RequestBody ProfitPreviewRequest request) {
        return ApiResponse.ok(saleService.previewProfit(request));
    }

    @PatchMapping("/{id}/approve-prices")
    @PreAuthorize("hasAuthority('SALE_PRICE_APPROVE')")
    public ApiResponse<SaleDto> approvePrices(@PathVariable Long id, @Valid @RequestBody(required = false) ApprovePricesRequest request) {
        return ApiResponse.ok("Prices approved", saleService.approvePrices(id, request));
    }

    @PatchMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    public ApiResponse<SaleDto> cancel(@PathVariable Long id) {
        return ApiResponse.ok("Sale cancelled", saleService.cancel(id));
    }
}
