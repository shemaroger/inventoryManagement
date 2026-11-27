package com.company.tai.company.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.company.dto.PaymentAccountDto;
import com.company.tai.company.dto.PaymentAccountRequest;
import com.company.tai.company.service.PaymentAccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/payment-accounts")
@RequiredArgsConstructor
public class PaymentAccountController {

    private final PaymentAccountService paymentAccountService;

    // Readable by any authenticated user — whoever records a sale or a payment picks from it.
    @GetMapping
    public ApiResponse<List<PaymentAccountDto>> list() {
        return ApiResponse.ok(paymentAccountService.list());
    }

    @PostMapping
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<PaymentAccountDto> create(@Valid @RequestBody PaymentAccountRequest request) {
        return ApiResponse.ok("Receiving account added", paymentAccountService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<PaymentAccountDto> update(@PathVariable Long id, @Valid @RequestBody PaymentAccountRequest request) {
        return ApiResponse.ok("Receiving account updated", paymentAccountService.update(id, request));
    }
}
