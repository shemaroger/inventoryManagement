package com.company.tai.stockrequest.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.stockrequest.dto.ApproveStockRequestRequest;
import com.company.tai.stockrequest.dto.CreatePoFromStockRequestRequest;
import com.company.tai.stockrequest.dto.CreateStockRequestRequest;
import com.company.tai.stockrequest.dto.RejectStockRequestRequest;
import com.company.tai.stockrequest.dto.StockRequestDto;
import com.company.tai.stockrequest.dto.StockRequestGenerationResultDto;
import com.company.tai.stockrequest.dto.UpdateStockRequestRequest;
import com.company.tai.stockrequest.entity.StockRequestStatus;
import com.company.tai.reorder.service.ReorderAutomation;
import com.company.tai.stockrequest.service.StockRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

// Storekeepers raise requests (STOCK_REQUEST_CREATE), administrators approve or reject them
// (STOCK_REQUEST_APPROVE), and purchasing (PURCHASE_MANAGE) turns an approved one into a PO.
@RestController
@RequestMapping("/api/stock-requests")
@RequiredArgsConstructor
public class StockRequestController {

    private final StockRequestService stockRequestService;
    private final ReorderAutomation reorderAutomation;

    @GetMapping
    @PreAuthorize("hasAnyAuthority('STOCK_REQUEST_CREATE','STOCK_REQUEST_APPROVE','PURCHASE_MANAGE')")
    public ApiResponse<Page<StockRequestDto>> search(
            @RequestParam(required = false) StockRequestStatus status,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(stockRequestService.search(status, warehouseId, search, PageRequest.of(page, size)));
    }

    @GetMapping("/summary")
    public ApiResponse<Map<String, Object>> summary() {
        return ApiResponse.ok(Map.of("pendingCount", stockRequestService.countPending()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('STOCK_REQUEST_CREATE','STOCK_REQUEST_APPROVE','PURCHASE_MANAGE')")
    public ApiResponse<StockRequestDto> getById(@PathVariable Long id) {
        return ApiResponse.ok(stockRequestService.getById(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('STOCK_REQUEST_CREATE')")
    public ApiResponse<StockRequestDto> create(@Valid @RequestBody CreateStockRequestRequest request) {
        StockRequestDto created = stockRequestService.create(request);
        return ApiResponse.ok("Stock request " + created.requestNumber() + " submitted for approval", created);
    }

    // Requester or approver, while still pending — checked in the service.
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('STOCK_REQUEST_CREATE','STOCK_REQUEST_APPROVE')")
    public ApiResponse<StockRequestDto> update(@PathVariable Long id, @Valid @RequestBody UpdateStockRequestRequest request) {
        StockRequestDto updated = stockRequestService.update(id, request);
        return ApiResponse.ok("Stock request " + updated.requestNumber() + " updated", updated);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('STOCK_REQUEST_APPROVE')")
    public ApiResponse<StockRequestDto> approve(@PathVariable Long id, @Valid @RequestBody(required = false) ApproveStockRequestRequest request) {
        ApproveStockRequestRequest effective = request != null ? request : new ApproveStockRequestRequest(null, null);
        return ApiResponse.ok("Stock request approved", stockRequestService.approve(id, effective));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('STOCK_REQUEST_APPROVE')")
    public ApiResponse<StockRequestDto> reject(@PathVariable Long id, @Valid @RequestBody RejectStockRequestRequest request) {
        return ApiResponse.ok("Stock request rejected", stockRequestService.reject(id, request));
    }

    // Finer-grained check (requester vs manager) happens in the service.
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyAuthority('STOCK_REQUEST_CREATE','STOCK_REQUEST_APPROVE','PURCHASE_MANAGE')")
    public ApiResponse<StockRequestDto> cancel(@PathVariable Long id) {
        return ApiResponse.ok("Stock request cancelled", stockRequestService.cancel(id));
    }

    @PostMapping("/{id}/create-po")
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public ApiResponse<StockRequestDto> createPurchaseOrder(@PathVariable Long id, @Valid @RequestBody CreatePoFromStockRequestRequest request) {
        return ApiResponse.ok("Draft purchase order created", stockRequestService.createPurchaseOrder(id, request));
    }

    @PostMapping("/generate")
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public ApiResponse<StockRequestGenerationResultDto> generate() {
        StockRequestGenerationResultDto result = reorderAutomation.generateRequestsNow();
        return ApiResponse.ok(result.requestsCreated() == 0
                ? "No new stock requests — every open reorder suggestion is already requested or recently turned down"
                : result.requestsCreated() + " stock request(s) generated", result);
    }
}
