package com.company.tai.purchasing.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.purchasing.dto.SupplierDto;
import com.company.tai.purchasing.dto.SupplierRequest;
import com.company.tai.purchasing.service.SupplierService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/suppliers")
@RequiredArgsConstructor
public class SupplierController {

    private final SupplierService supplierService;

    @GetMapping
    @PreAuthorize("hasAuthority('PURCHASE_VIEW')")
    public ApiResponse<List<SupplierDto>> listAll() {
        return ApiResponse.ok(supplierService.listAll());
    }

    @PostMapping
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public ApiResponse<SupplierDto> create(@Valid @RequestBody SupplierRequest request) {
        return ApiResponse.ok("Supplier created", supplierService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public ApiResponse<SupplierDto> update(@PathVariable Long id, @Valid @RequestBody SupplierRequest request) {
        return ApiResponse.ok("Supplier updated", supplierService.update(id, request));
    }

    @PatchMapping("/{id}/deactivate")
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public ApiResponse<Void> deactivate(@PathVariable Long id) {
        supplierService.deactivate(id);
        return ApiResponse.ok("Supplier deactivated", null);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        supplierService.delete(id);
        return ApiResponse.ok("Supplier deleted", null);
    }
}
