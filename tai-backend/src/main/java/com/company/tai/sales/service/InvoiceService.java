package com.company.tai.sales.service;

import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.returns.service.SalesReturnService;
import com.company.tai.sales.dto.InvoiceDto;
import com.company.tai.sales.dto.SaleDto;
import com.company.tai.sales.entity.Customer;
import com.company.tai.sales.entity.Sale;
import com.company.tai.sales.entity.SaleStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
public class InvoiceService {

    private final SaleService saleService;
    private final SalesReturnService salesReturnService;

    @Transactional(readOnly = true)
    public InvoiceDto getForSale(Long saleId) {
        Sale sale = saleService.findOrThrow(saleId);
        // A REVERSED sale keeps its invoice — the invoice was issued and is cancelled by a credit
        // note, never deleted — so it stays downloadable (and shows a zero balance).
        boolean invoiced = sale.getStatus() == SaleStatus.COMPLETED || sale.getStatus() == SaleStatus.REVERSED;
        if (!invoiced || sale.getInvoiceNumber() == null) {
            throw new BusinessRuleException(
                    "Sale #" + saleId + " has no invoice — invoices are issued when a sale is COMPLETED (current status: "
                            + sale.getStatus() + ")");
        }

        SaleDto saleDto = saleService.toDto(sale);
        BigDecimal total = saleDto.totalAmount();
        BigDecimal amountPaid = salesReturnService.amountPaid(sale);
        BigDecimal amountCredited = salesReturnService.amountCredited(saleId);
        BigDecimal amountRefunded = salesReturnService.amountRefunded(saleId);

        Customer c = sale.getCustomer();
        return new InvoiceDto(
                sale.getInvoiceNumber(),
                sale.getInvoiceDate(),
                saleDto,
                new InvoiceDto.InvoiceCustomerDto(c.getName(), c.getContactPerson(), c.getPhone(), c.getEmail(), c.getAddress()),
                amountPaid,
                amountCredited,
                amountRefunded,
                total.subtract(amountPaid).subtract(amountCredited)
        );
    }
}
