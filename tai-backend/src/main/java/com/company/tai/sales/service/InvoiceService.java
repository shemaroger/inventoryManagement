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
        SaleDto saleDto = saleService.toDto(sale);
        Customer c = sale.getCustomer();
        var customerDto = new InvoiceDto.InvoiceCustomerDto(c.getName(), c.getContactPerson(), c.getPhone(), c.getEmail(), c.getAddress());

        // Before completion there is no invoice yet — the same document prints as a quotation
        // (or proforma invoice once confirmed), with nothing paid and no invoice number.
        if (!invoiced) {
            if (sale.getStatus() == SaleStatus.CANCELLED) {
                throw new BusinessRuleException("Sale #" + saleId + " was cancelled — there is nothing to print");
            }
            return new InvoiceDto(null, null, saleDto, customerDto, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, saleDto.totalAmount());
        }

        BigDecimal total = saleDto.totalAmount();
        BigDecimal amountPaid = salesReturnService.amountPaid(sale);
        BigDecimal amountCredited = salesReturnService.amountCredited(saleId);
        BigDecimal amountRefunded = salesReturnService.amountRefunded(saleId);

        return new InvoiceDto(
                sale.getInvoiceNumber(),
                sale.getInvoiceDate(),
                saleDto,
                customerDto,
                amountPaid,
                amountCredited,
                amountRefunded,
                total.subtract(amountPaid).subtract(amountCredited)
        );
    }
}
