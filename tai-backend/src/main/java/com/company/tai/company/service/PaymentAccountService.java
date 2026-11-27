package com.company.tai.company.service;

import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.company.dto.PaymentAccountDto;
import com.company.tai.company.dto.PaymentAccountRequest;
import com.company.tai.company.entity.PaymentAccount;
import com.company.tai.company.repository.PaymentAccountRepository;
import com.company.tai.sales.entity.SalePaymentMethod;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PaymentAccountService {

    private final PaymentAccountRepository paymentAccountRepository;

    @Transactional(readOnly = true)
    public List<PaymentAccountDto> list() {
        return paymentAccountRepository.findAllByOrderByMethodAscProviderAscAccountNumberAsc()
                .stream().map(PaymentAccountService::toDto).toList();
    }

    @Transactional
    public PaymentAccountDto create(PaymentAccountRequest request) {
        PaymentAccount account = new PaymentAccount();
        apply(account, request);
        return toDto(paymentAccountRepository.save(account));
    }

    @Transactional
    public PaymentAccountDto update(Long id, PaymentAccountRequest request) {
        PaymentAccount account = findOrThrow(id);
        apply(account, request);
        return toDto(paymentAccountRepository.save(account));
    }

    private void apply(PaymentAccount account, PaymentAccountRequest request) {
        if (request.method() == SalePaymentMethod.CASH) {
            throw new BusinessRuleException("A receiving account is a mobile money number or a bank account, not cash");
        }
        String number = request.accountNumber().trim();
        if (paymentAccountRepository.existsByMethodAndAccountNumberAndIdNot(request.method(), number,
                account.getId() == null ? -1L : account.getId())) {
            throw new BusinessRuleException(number + " is already in the list");
        }
        account.setMethod(request.method());
        account.setProvider(request.provider().trim());
        account.setAccountNumber(number);
        account.setAccountName(request.accountName() == null || request.accountName().isBlank() ? null : request.accountName().trim());
        if (request.active() != null) account.setActive(request.active());
    }

    // The account that received money paid by `method`. Cash has none. When the company has
    // listed accounts for the method, one of them must be chosen; `current` (the one already on
    // the record being edited) stays allowed even if it has since been deactivated.
    @Transactional(readOnly = true)
    public PaymentAccount resolveReceiving(SalePaymentMethod method, Long accountId, PaymentAccount current) {
        return resolve(method, accountId, current, false);
    }

    // The same, for money going out (an expense paid from one of the company's numbers/accounts).
    @Transactional(readOnly = true)
    public PaymentAccount resolvePaying(SalePaymentMethod method, Long accountId) {
        return resolve(method, accountId, null, true);
    }

    private PaymentAccount resolve(SalePaymentMethod method, Long accountId, PaymentAccount current, boolean paying) {
        if (method == null || method == SalePaymentMethod.CASH) {
            if (accountId != null) {
                throw new BusinessRuleException("Cash doesn't go through a mobile money number or bank account — leave the account empty");
            }
            return null;
        }
        String what = method == SalePaymentMethod.MOBILE_MONEY ? "mobile money number" : "bank account";
        if (accountId == null) {
            if (paymentAccountRepository.existsByMethodAndActiveTrue(method)) {
                throw new BusinessRuleException(paying ? "Choose which " + what + " the money was paid from"
                        : "Choose which " + what + " received the money");
            }
            return null;
        }
        PaymentAccount account = findOrThrow(accountId);
        if (account.getMethod() != method) {
            throw new BusinessRuleException(account.label() + " is not a " + what);
        }
        boolean unchanged = current != null && current.getId().equals(account.getId());
        if (!account.isActive() && !unchanged) {
            throw new BusinessRuleException(account.label() + " is no longer in use — choose another " + what);
        }
        return account;
    }

    private PaymentAccount findOrThrow(Long id) {
        return paymentAccountRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Receiving account not found with id: " + id));
    }

    public static PaymentAccountDto toDto(PaymentAccount a) {
        return new PaymentAccountDto(a.getId(), a.getMethod(), a.getProvider(), a.getAccountNumber(),
                a.getAccountName(), a.isActive(), a.label());
    }
}
