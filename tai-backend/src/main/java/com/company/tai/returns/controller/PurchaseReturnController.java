package com.company.tai.returns.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.returns.dto.CreatePurchaseReturnRequest;
import com.company.tai.returns.dto.PurchaseReturnDto;
import com.company.tai.returns.service.PurchaseReturnService;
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
public class PurchaseReturnController {

    private final PurchaseReturnService purchaseReturnService;

    @GetMapping("/purchase-returns")
    @PreAuthorize("hasAuthority('PURCHASE_VIEW')")
    public ApiResponse<Page<PurchaseReturnDto>> search(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(purchaseReturnService.search(search, PageRequest.of(page, size)));
    }

    @GetMapping("/purchase-returns/{id}")
    @PreAuthorize("hasAuthority('PURCHASE_VIEW')")
    public ApiResponse<PurchaseReturnDto> getById(@PathVariable Long id) {
        return ApiResponse.ok(purchaseReturnService.getById(id));
    }

    @GetMapping("/purchase-orders/{poId}/returns")
    @PreAuthorize("hasAuthority('PURCHASE_VIEW')")
    public ApiResponse<List<PurchaseReturnDto>> listForPurchaseOrder(@PathVariable Long poId) {
        return ApiResponse.ok(purchaseReturnService.listForPurchaseOrder(poId));
    }

    // Same roles as receiving the PO in the first place.
    @PostMapping("/purchase-orders/{poId}/returns")
    @PreAuthorize("hasAuthority('RETURN_PROCESS')")
    public ApiResponse<PurchaseReturnDto> create(@PathVariable Long poId, @Valid @RequestBody CreatePurchaseReturnRequest request) {
        PurchaseReturnDto created = purchaseReturnService.create(poId, request);
        return ApiResponse.ok("Supplier return " + created.returnNumber() + " recorded", created);
    }
}
