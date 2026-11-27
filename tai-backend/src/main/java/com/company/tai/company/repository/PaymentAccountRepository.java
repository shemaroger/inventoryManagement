package com.company.tai.company.repository;

import com.company.tai.company.entity.PaymentAccount;
import com.company.tai.sales.entity.SalePaymentMethod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PaymentAccountRepository extends JpaRepository<PaymentAccount, Long> {

    List<PaymentAccount> findAllByOrderByMethodAscProviderAscAccountNumberAsc();

    boolean existsByMethodAndActiveTrue(SalePaymentMethod method);

    boolean existsByMethodAndAccountNumberAndIdNot(SalePaymentMethod method, String accountNumber, Long id);
}
