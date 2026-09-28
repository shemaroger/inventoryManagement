package com.company.tai.sales.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

// Everything a printed invoice needs beyond the sale itself: the buyer's contact details and
// how much of the total is still owed. The seller's letterhead comes from /api/company-settings.
public record InvoiceDto(
        String invoiceNumber,
        LocalDate invoiceDate,
        SaleDto sale,
        InvoiceCustomerDto customer,
        BigDecimal amountPaid,
        // Returns settled against the customer's account (credit notes) reduce what is owed;
        // returns refunded in cash/bank are shown for information only.
        BigDecimal amountCredited,
        BigDecimal amountRefunded,
        BigDecimal balanceDue
) {
    public record InvoiceCustomerDto(
            String name,
            String contactPerson,
            String phone,
            String email,
            String address
    ) {}
}
