package com.company.tai.returns.service;

import com.company.tai.accounting.service.JournalService;
import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.common.sequence.DocumentNumberService;
import com.company.tai.common.tax.VatConstants;
import com.company.tai.inventory.dto.StockAdjustmentRequest;
import com.company.tai.inventory.entity.AdjustmentType;
import com.company.tai.inventory.service.StockService;
import com.company.tai.returns.dto.CreateSalesReturnRequest;
import com.company.tai.returns.dto.ReverseSaleRequest;
import com.company.tai.returns.dto.SaleReversalPreviewDto;
import com.company.tai.returns.dto.SalesReturnDto;
import com.company.tai.returns.dto.SalesReturnLineRequest;
import com.company.tai.returns.entity.RefundMethod;
import com.company.tai.returns.entity.ReturnedItemCondition;
import com.company.tai.returns.entity.SalesReturn;
import com.company.tai.returns.entity.SalesReturnLine;
import com.company.tai.returns.repository.SalesReturnLineRepository;
import com.company.tai.returns.repository.SalesReturnRepository;
import com.company.tai.sales.entity.Customer;
import com.company.tai.sales.entity.PaymentType;
import com.company.tai.sales.entity.Sale;
import com.company.tai.sales.entity.SaleLine;
import com.company.tai.sales.entity.SalePayment;
import com.company.tai.sales.entity.SaleStatus;
import com.company.tai.sales.repository.SalePaymentRepository;
import com.company.tai.sales.repository.SaleRepository;
import com.company.tai.sales.service.SaleService;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Customer returns against a COMPLETED sale. Each return is a credit note (CN-xxxxxx) that, in
 * one transaction: puts RESTOCK items back into the sale's warehouse, settles the value with the
 * customer (refund, or credit against what they owe), and posts the reversing journal entry.
 *
 * <p>A reversal ({@link #reverse}) is the same mechanism applied to everything still outstanding
 * on the sale: one credit note that restocks it all, clears whatever the customer still owes,
 * refunds whatever they paid, and marks the sale REVERSED.
 *
 * <p>Also the one place that knows how much of a sale has been paid, credited and refunded, so
 * InvoiceService, SalePaymentService and the customer statement all agree on "balance owed".
 */
@Service
@RequiredArgsConstructor
public class SalesReturnService {

    private final SalesReturnRepository salesReturnRepository;
    private final SalesReturnLineRepository salesReturnLineRepository;
    private final SaleRepository saleRepository;
    private final SalePaymentRepository salePaymentRepository;
    private final SaleService saleService;
    private final StockService stockService;
    private final JournalService journalService;
    private final DocumentNumberService documentNumberService;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public Page<SalesReturnDto> search(String searchText, Pageable pageable) {
        return salesReturnRepository.search(searchText, pageable).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public SalesReturnDto getById(Long id) {
        return toDto(salesReturnRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer return not found with id: " + id)));
    }

    @Transactional(readOnly = true)
    public List<SalesReturnDto> listForSale(Long saleId) {
        return salesReturnRepository.findBySaleIdOrderByCreatedAtAsc(saleId).stream().map(this::toDto).toList();
    }

    @Transactional
    public SalesReturnDto create(Long saleId, CreateSalesReturnRequest request) {
        // Locked so two returns against the same sale can't both pass the "still returnable"
        // and "still refundable" checks below.
        Sale sale = saleRepository.findByIdForUpdate(saleId)
                .orElseThrow(() -> new ResourceNotFoundException("Sale not found with id: " + saleId));
        if (sale.getStatus() != SaleStatus.COMPLETED) {
            throw new BusinessRuleException("Goods can only be returned against a COMPLETED sale (Sale #" + saleId
                    + " is " + sale.getStatus() + ")");
        }

        LocalDate earliest = sale.getInvoiceDate() != null ? sale.getInvoiceDate() : sale.getSaleDate();
        LocalDate returnDate = ReturnDates.resolve(request.returnDate(), earliest, "the sale's invoice date");

        SalesReturn salesReturn = SalesReturn.builder()
                .sale(sale)
                .returnDate(returnDate)
                .refundMethod(request.refundMethod())
                .reason(request.reason().trim())
                .createdBy(currentUser())
                .build();

        Set<Long> seenLines = new HashSet<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (SalesReturnLineRequest lineReq : request.lines()) {
            if (!seenLines.add(lineReq.saleLineId())) {
                throw new BusinessRuleException("Sale line " + lineReq.saleLineId() + " appears more than once in this return");
            }
            SaleLine saleLine = sale.getLines().stream()
                    .filter(l -> l.getId().equals(lineReq.saleLineId()))
                    .findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Sale line " + lineReq.saleLineId() + " not found on Sale #" + saleId));

            BigDecimal alreadyReturned = salesReturnLineRepository.sumQuantityBySaleLineId(saleLine.getId());
            BigDecimal returnable = saleLine.getQuantity().subtract(alreadyReturned);
            if (lineReq.quantity().compareTo(returnable) > 0) {
                throw new BusinessRuleException("Cannot return " + lineReq.quantity() + " of " + saleLine.getProduct().getSku()
                        + " — only " + returnable + " of the " + saleLine.getQuantity() + " sold are still returnable");
            }

            // Same price and discount the customer was actually charged on the original sale.
            BigDecimal lineTotal = saleLine.getUnitPrice()
                    .multiply(lineReq.quantity())
                    .multiply(BigDecimal.ONE.subtract(saleLine.getDiscountPercent().divide(BigDecimal.valueOf(100))))
                    .setScale(2, RoundingMode.HALF_UP);
            subtotal = subtotal.add(lineTotal);

            salesReturn.getLines().add(SalesReturnLine.builder()
                    .salesReturn(salesReturn)
                    .saleLine(saleLine)
                    .product(saleLine.getProduct())
                    .quantity(lineReq.quantity())
                    .unitPrice(saleLine.getUnitPrice())
                    .discountPercent(saleLine.getDiscountPercent())
                    .lineTotal(lineTotal)
                    .condition(lineReq.condition())
                    .build());
        }

        BigDecimal vatAmount = VatConstants.vatOn(subtotal);
        BigDecimal total = subtotal.add(vatAmount);
        salesReturn.setSubtotal(subtotal);
        salesReturn.setVatAmount(vatAmount);
        salesReturn.setTotalAmount(total);

        validateSettlement(sale, request.refundMethod(), total);
        if (request.refundMethod() == RefundMethod.ACCOUNT_CREDIT) {
            salesReturn.setCreditedAmount(total);
        } else {
            salesReturn.setRefundedAmount(total);
        }

        // Drawn after every check above so a rejected return never consumes a number.
        salesReturn.setReturnNumber(documentNumberService.next(DocumentNumberService.CREDIT_NOTE, "CN-"));
        SalesReturn saved = salesReturnRepository.save(salesReturn);

        applyEffects(saved);
        return toDto(saved);
    }

    // Everything a saved credit note does outside its own rows, shared by returns and reversals.
    private void applyEffects(SalesReturn saved) {
        Sale sale = saved.getSale();
        // DAMAGED items are deliberately not put back into stock — they were never going to be
        // sellable again; their cost is written off in postSalesReturnEntry() instead.
        for (SalesReturnLine line : saved.getLines()) {
            if (line.getCondition() != ReturnedItemCondition.RESTOCK) continue;
            stockService.applyAdjustmentWithoutLedgerPosting(new StockAdjustmentRequest(
                    line.getProduct().getId(),
                    sale.getWarehouse().getId(),
                    AdjustmentType.RETURN_IN,
                    line.getQuantity(),
                    (saved.isReversal() ? "Sale reversal " : "Customer return ") + saved.getReturnNumber() + " (Sale #" + sale.getId() + ")"
            ));
        }

        if (saved.getCreditedAmount().compareTo(BigDecimal.ZERO) > 0) {
            Customer customer = sale.getCustomer();
            customer.setCurrentBalance(customer.getCurrentBalance().subtract(saved.getCreditedAmount()));
        }

        journalService.postSalesReturnEntry(saved);
    }

    // ---------- Reversal ----------

    // Everything still outstanding on the sale, and how it would be settled. Amounts are derived
    // from the sale's own totals minus earlier credit notes — not from re-rounded line totals — so
    // the reversal cancels exactly what completion posted and the sale nets to zero, to the cent.
    private record ReversalPlan(List<SalesReturnLine> lines, BigDecimal subtotal, BigDecimal vatAmount,
                                BigDecimal total, BigDecimal credited, BigDecimal refunded) {}

    private ReversalPlan planReversal(Sale sale) {
        List<SalesReturn> previous = salesReturnRepository.findBySaleIdOrderByCreatedAtAsc(sale.getId());

        List<SalesReturnLine> lines = new ArrayList<>();
        BigDecimal linesTotal = BigDecimal.ZERO;
        for (SaleLine saleLine : sale.getLines()) {
            BigDecimal remaining = saleLine.getQuantity().subtract(salesReturnLineRepository.sumQuantityBySaleLineId(saleLine.getId()));
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) continue;
            BigDecimal lineTotal = saleLine.getUnitPrice()
                    .multiply(remaining)
                    .multiply(BigDecimal.ONE.subtract(saleLine.getDiscountPercent().divide(BigDecimal.valueOf(100))))
                    .setScale(2, RoundingMode.HALF_UP);
            linesTotal = linesTotal.add(lineTotal);
            lines.add(SalesReturnLine.builder()
                    .saleLine(saleLine)
                    .product(saleLine.getProduct())
                    .quantity(remaining)
                    .unitPrice(saleLine.getUnitPrice())
                    .discountPercent(saleLine.getDiscountPercent())
                    .lineTotal(lineTotal)
                    .condition(ReturnedItemCondition.RESTOCK)
                    .build());
        }

        BigDecimal saleSubtotal = saleService.saleTotal(sale);
        BigDecimal subtotal = saleSubtotal.setScale(2, RoundingMode.HALF_UP)
                .subtract(previous.stream().map(SalesReturn::getSubtotal).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal vatAmount = VatConstants.vatOn(saleSubtotal)
                .subtract(previous.stream().map(SalesReturn::getVatAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal total = subtotal.add(vatAmount);

        // Absorb the (sub-cent-per-line) rounding difference into the last line so the credit
        // note's lines add up to its subtotal.
        if (!lines.isEmpty()) {
            SalesReturnLine last = lines.get(lines.size() - 1);
            last.setLineTotal(last.getLineTotal().add(subtotal.subtract(linesTotal)));
        }

        // Clear what's still owed first; anything beyond that was paid and must be refunded.
        BigDecimal owed = balanceOwed(sale).max(BigDecimal.ZERO);
        BigDecimal credited = total.min(owed);
        BigDecimal refunded = total.subtract(credited);
        return new ReversalPlan(lines, subtotal, vatAmount, total, credited, refunded);
    }

    @Transactional(readOnly = true)
    public SaleReversalPreviewDto previewReversal(Long saleId) {
        Sale sale = findCompletedSale(saleRepository.findById(saleId), saleId);
        ReversalPlan plan = planReversal(sale);
        return new SaleReversalPreviewDto(
                sale.getId(), sale.getInvoiceNumber(),
                plan.lines().stream().map(l -> new SaleReversalPreviewDto.Line(
                        l.getSaleLine().getId(), l.getProduct().getName(), l.getProduct().getSku(), l.getQuantity(), l.getLineTotal())).toList(),
                plan.subtotal(), plan.vatAmount(), plan.total(), plan.credited(), plan.refunded(),
                plan.refunded().compareTo(BigDecimal.ZERO) > 0
        );
    }

    @Transactional
    public SalesReturnDto reverse(Long saleId, ReverseSaleRequest request) {
        Sale sale = findCompletedSale(saleRepository.findByIdForUpdate(saleId), saleId);
        ReversalPlan plan = planReversal(sale);
        if (plan.lines().isEmpty()) {
            throw new BusinessRuleException("Everything on Sale #" + saleId + " has already been returned — there is nothing left to reverse");
        }

        boolean refundNeeded = plan.refunded().compareTo(BigDecimal.ZERO) > 0;
        if (refundNeeded && (request.refundMethod() == null || !request.refundMethod().movesMoney())) {
            throw new BusinessRuleException("The customer has paid " + plan.refunded() + " on Sale #" + saleId
                    + " — choose how it is refunded (cash, mobile money or bank transfer)");
        }

        LocalDate earliest = sale.getInvoiceDate() != null ? sale.getInvoiceDate() : sale.getSaleDate();
        SalesReturn reversal = SalesReturn.builder()
                .sale(sale)
                .returnDate(ReturnDates.resolve(request.reversalDate(), earliest, "the sale's invoice date"))
                .refundMethod(refundNeeded ? request.refundMethod() : RefundMethod.ACCOUNT_CREDIT)
                .reason(request.reason().trim())
                .subtotal(plan.subtotal())
                .vatAmount(plan.vatAmount())
                .totalAmount(plan.total())
                .creditedAmount(plan.credited())
                .refundedAmount(plan.refunded())
                .reversal(true)
                .createdBy(currentUser())
                .build();
        for (SalesReturnLine line : plan.lines()) {
            line.setSalesReturn(reversal);
            reversal.getLines().add(line);
        }

        reversal.setReturnNumber(documentNumberService.next(DocumentNumberService.CREDIT_NOTE, "CN-"));
        SalesReturn saved = salesReturnRepository.save(reversal);
        applyEffects(saved);
        sale.setStatus(SaleStatus.REVERSED);
        return toDto(saved);
    }

    private Sale findCompletedSale(Optional<Sale> found, Long saleId) {
        Sale sale = found.orElseThrow(() -> new ResourceNotFoundException("Sale not found with id: " + saleId));
        if (sale.getStatus() != SaleStatus.COMPLETED) {
            throw new BusinessRuleException("Only a COMPLETED sale can be reversed (Sale #" + saleId + " is " + sale.getStatus()
                    + (sale.getStatus() == SaleStatus.QUOTATION || sale.getStatus() == SaleStatus.CONFIRMED ? " — cancel it instead" : "") + ")");
        }
        return sale;
    }


    // A refund can't hand back more money than the customer actually paid on this sale, and an
    // account credit can't take the sale's receivable below zero — either would create money
    // (or a balance) out of nothing.
    private void validateSettlement(Sale sale, RefundMethod method, BigDecimal total) {
        if (method == RefundMethod.ACCOUNT_CREDIT) {
            if (sale.getPaymentType() != PaymentType.CREDIT) {
                throw new BusinessRuleException("Account credit is only possible on a CREDIT sale — refund this CASH sale "
                        + "in cash, mobile money or bank transfer instead");
            }
            BigDecimal owed = balanceOwed(sale);
            if (total.compareTo(owed) > 0) {
                throw new BusinessRuleException("Credit note total " + total + " exceeds the " + owed
                        + " the customer still owes on Sale #" + sale.getId() + " — refund the difference as a separate return");
            }
        } else {
            BigDecimal refundable = amountPaid(sale).subtract(amountRefunded(sale.getId())).setScale(2, RoundingMode.HALF_UP);
            if (total.compareTo(refundable) > 0) {
                throw new BusinessRuleException("Refund of " + total + " exceeds the " + refundable
                        + " the customer has paid on Sale #" + sale.getId() + " and not yet been refunded"
                        + (sale.getPaymentType() == PaymentType.CREDIT ? " — use ACCOUNT_CREDIT to reduce what they owe instead" : ""));
            }
        }
    }

    // What the customer has handed over for this sale: a CASH sale is settled in full at
    // completion (JournalService.postSaleEntry debits Cash for the whole amount); a CREDIT sale
    // only by its recorded payments.
    public BigDecimal amountPaid(Sale sale) {
        if (sale.getPaymentType() == PaymentType.CASH) {
            return saleService.grandTotal(sale);
        }
        return salePaymentRepository.findBySaleIdOrderByPaymentDateDesc(sale.getId()).stream()
                .map(SalePayment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal amountCredited(Long saleId) {
        return salesReturnRepository.sumCreditedBySale(saleId);
    }

    public BigDecimal amountRefunded(Long saleId) {
        return salesReturnRepository.sumRefundedBySale(saleId);
    }

    // Receivable still outstanding on this sale — what completion added to Customer.currentBalance,
    // less payments and account-credit returns. Always zero for a CASH sale.
    public BigDecimal balanceOwed(Sale sale) {
        if (sale.getPaymentType() != PaymentType.CREDIT) return BigDecimal.ZERO;
        return saleService.grandTotal(sale)
                .subtract(amountPaid(sale))
                .subtract(amountCredited(sale.getId()))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email).orElse(null);
    }

    private SalesReturnDto toDto(SalesReturn r) {
        Sale sale = r.getSale();
        List<SalesReturnDto.Line> lines = r.getLines().stream()
                .map(l -> new SalesReturnDto.Line(
                        l.getId(), l.getSaleLine().getId(), l.getProduct().getId(), l.getProduct().getName(), l.getProduct().getSku(),
                        l.getQuantity(), l.getUnitPrice(), l.getDiscountPercent(), l.getLineTotal(), l.getCondition()))
                .toList();
        return new SalesReturnDto(
                r.getId(), r.getReturnNumber(), sale.getId(), sale.getInvoiceNumber(),
                sale.getCustomer().getId(), sale.getCustomer().getName(), sale.getWarehouse().getName(),
                r.getReturnDate(), r.getRefundMethod(), r.getReason(), lines,
                r.getSubtotal(), r.getVatAmount(), r.getTotalAmount(),
                r.getCreditedAmount(), r.getRefundedAmount(), r.isReversal(),
                r.getCreatedBy() != null ? r.getCreatedBy().getFullName() : null,
                r.getCreatedAt()
        );
    }
}
