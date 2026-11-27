package com.company.tai.asset.controller;

import com.company.tai.asset.dto.*;
import com.company.tai.asset.entity.AssetCategory;
import com.company.tai.asset.service.FixedAssetService;
import com.company.tai.common.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/fixed-assets")
@RequiredArgsConstructor
public class FixedAssetController {

    private static final String CAN_VIEW = "hasAnyAuthority('ACCOUNTING_VIEW','ASSET_MANAGE')";

    private final FixedAssetService fixedAssetService;

    @GetMapping
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<List<FixedAssetDto>> list() {
        return ApiResponse.ok(fixedAssetService.list());
    }

    @GetMapping("/summary")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<FixedAssetSummaryDto> summary() {
        return ApiResponse.ok(fixedAssetService.summary());
    }

    // The kinds of asset and their usual useful life in months (none for land).
    @GetMapping("/categories")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<List<Map<String, Object>>> categories() {
        return ApiResponse.ok(Arrays.stream(AssetCategory.values())
                .map(c -> {
                    Map<String, Object> m = new java.util.LinkedHashMap<>();
                    m.put("code", c.name());
                    m.put("label", c.label);
                    m.put("defaultLifeMonths", c.defaultLifeMonths);
                    return m;
                }).toList());
    }

    @GetMapping("/{id}")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<FixedAssetDto> get(@PathVariable Long id) {
        return ApiResponse.ok(fixedAssetService.get(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ASSET_MANAGE')")
    public ApiResponse<FixedAssetDto> create(@Valid @RequestBody CreateFixedAssetRequest request) {
        return ApiResponse.ok("Fixed asset registered", fixedAssetService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('ASSET_MANAGE')")
    public ApiResponse<FixedAssetDto> update(@PathVariable Long id, @Valid @RequestBody CreateFixedAssetRequest request) {
        return ApiResponse.ok("Fixed asset updated", fixedAssetService.update(id, request));
    }

    @PostMapping("/{id}/dispose")
    @PreAuthorize("hasAuthority('ASSET_MANAGE')")
    public ApiResponse<FixedAssetDto> dispose(@PathVariable Long id, @Valid @RequestBody DisposeFixedAssetRequest request) {
        return ApiResponse.ok("Fixed asset disposed of", fixedAssetService.dispose(id, request));
    }

    @PostMapping("/{id}/void")
    @PreAuthorize("hasAuthority('ASSET_MANAGE')")
    public ApiResponse<FixedAssetDto> voidAsset(@PathVariable Long id, @Valid @RequestBody VoidFixedAssetRequest request) {
        return ApiResponse.ok("Fixed asset voided", fixedAssetService.voidAsset(id, request));
    }

    @PostMapping("/{id}/reinstate")
    @PreAuthorize("hasAuthority('ASSET_MANAGE')")
    public ApiResponse<FixedAssetDto> reinstate(@PathVariable Long id, @Valid @RequestBody VoidFixedAssetRequest request) {
        return ApiResponse.ok("Disposal undone — the asset is back in use", fixedAssetService.reinstate(id, request));
    }

    // month = YYYY-MM; default: last month.
    @GetMapping("/depreciation/preview")
    @PreAuthorize(CAN_VIEW)
    public ApiResponse<DepreciationRunDto> preview(@RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return ApiResponse.ok(fixedAssetService.preview(month != null ? month : YearMonth.now().minusMonths(1)));
    }

    @PostMapping("/depreciation/run")
    @PreAuthorize("hasAuthority('ASSET_MANAGE')")
    public ApiResponse<DepreciationRunDto> run(@RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return ApiResponse.ok("Depreciation posted", fixedAssetService.run(month != null ? month : YearMonth.now().minusMonths(1)));
    }
}
