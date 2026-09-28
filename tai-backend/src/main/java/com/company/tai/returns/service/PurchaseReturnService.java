package com.company.tai.returns.service;

import com.company.tai.accounting.service.JournalService;
import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.common.sequence.DocumentNumberService;
import com.company.tai.common.tax.VatConstants;
import com.company.tai.inventory.dto.StockAdjustmentRequest;
import com.company.tai.inventory.entity.AdjustmentType;
import com.company.tai.inventory.service.StockService;
import com.company.tai.purchasing.entity.PurchaseOrder;
import com.company.tai.purchasing.entity.PurchaseOrderLine;
import com.company.tai.purchasing.entity.PurchasePaymentType;
import com.company.tai.purchasing.entity.SupplierPayment;
import com.company.tai.purchasing.repository.PurchaseOrderRepository;
import com.company.tai.purchasing.repository.SupplierPaymentRepository;
import com.company.tai.returns.dto.CreatePurchaseReturnRequest;
import com.company.tai.returns.dto.PurchaseReturnDto;
import com.company.tai.returns.dto.PurchaseReturnLineRequest;
import com.company.tai.returns.entity.PurchaseReturn;
import com.company.tai.returns.entity.PurchaseReturnLine;
import com.company.tai.returns.entity.RefundMethod;
import com.company.tai.returns.repository.PurchaseReturnLineRepository;
import com.company.tai.returns.repository.PurchaseReturnRepository;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Returns of received goods to the supplier. Each return is a debit note (DN-xxxxxx) that, in one
 * transaction: takes the goods out of the PO's warehouse, settles the value with the supplier
 * (refund, or reduction of what we owe) and posts the reversing journal entry.
 *
 * <p>Also the one place that knows how much of a PO has been paid, credited and refunded, so
 * SupplierPaymentService's overpayment guard accounts for returns.
 */
@Service
@RequiredArgsConstructor
public class PurchaseReturnService {

    private final PurchaseReturnRepository purchaseReturnRepository;
    private final PurchaseReturnLineRepository purchaseReturnLineRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final SupplierPaymentRepository supplierPaymentRepository;
    private final StockService stockService;
    private final JournalService journalService;
    private final DocumentNumberService documentNumberService;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public Page<PurchaseReturnDto> search(String searchText, Pageable pageable) {
        return purchaseReturnRepository.search(searchText, pageable).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public PurchaseReturnDto getById(Long id) {
        return toDto(purchaseReturnRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found with id: " + id)));
    }

    @Transactional(readOnly = true)
    public List<PurchaseReturnDto> listForPurchaseOrder(Long purchaseOrderId) {
        return purchaseReturnRepository.findByPurchaseOrderIdOrderByCreatedAtAsc(purchaseOrderId).stream().map(this::toDto).toList();
    }

    @Transactional
    public PurchaseReturnDto create(Long purchaseOrderId, CreatePurchaseReturnRequest request) {
        PurchaseOrder po = purchaseOrderRepository.findByIdForUpdate(purchaseOrderId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase order not found with id: " + purchaseOrderId));

        LocalDate returnDate = ReturnDates.resolve(request.returnDate(), po.getOrderDate(), "the purchase order date");

        PurchaseReturn purchaseReturn = PurchaseReturn.builder()
                .purchaseOrder(po)
                .returnDate(returnDate)
                .refundMethod(request.refundMethod())
                .reason(request.reason().trim())
                .createdBy(currentUser())
                .build();

        Set<Long> seenLines = new HashSet<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (PurchaseReturnLineRequest lineReq : request.lines()) {
            if (!seenLines.add(lineReq.purchaseOrderLineId())) {
                throw new BusinessRuleException("Purchase order line " + lineReq.purchaseOrderLineId() + " appears more than once in this return");
            }
            PurchaseOrderLine poLine = po.getLines().stream()
                    .filter(l -> l.getId().equals(lineReq.purchaseOrderLineId()))
                    .findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Purchase order line " + lineReq.purchaseOrderLineId() + " not found on PO #" + purchaseOrderId));

            // Only goods that actually arrived can go back — ordered-but-unreceived quantity is
            // handled by cancelling the PO, not by a return.
            BigDecimal alreadyReturned = purchaseReturnLineRepository.sumQuantityByPurchaseOrderLineId(poLine.getId());
            BigDecimal returnable = poLine.getQuantityReceived().subtract(alreadyReturned);
            if (lineReq.quantity().compareTo(returnable) > 0) {
                throw new BusinessRuleException("Cannot return " + lineReq.quantity() + " of " + poLine.getProduct().getSku()
                        + " — only " + returnable + " of the " + poLine.getQuantityReceived() + " received are still returnable");
            }

            BigDecimal lineTotal = poLine.getUnitCost().multiply(lineReq.quantity()).setScale(2, RoundingMode.HALF_UP);
            subtotal = subtotal.add(lineTotal);

            purchaseReturn.getLines().add(PurchaseReturnLine.builder()
                    .purchaseReturn(purchaseReturn)
                    .purchaseOrderLine(poLine)
                    .product(poLine.getProduct())
                    .quantity(lineReq.quantity())
                    .unitCost(poLine.getUnitCost())
                    .lineTotal(lineTotal)
                    .build());
        }

        BigDecimal vatAmount = VatConstants.vatOn(subtotal);
        BigDecimal total = subtotal.add(vatAmount);
        purchaseReturn.setSubtotal(subtotal);
        purchaseReturn.setVatAmount(vatAmount);
        purchaseReturn.setTotalAmount(total);

        validateSettlement(po, request.refundMethod(), total);

        purchaseReturn.setReturnNumber(documentNumberService.next(DocumentNumberService.DEBIT_NOTE, "DN-"));
        PurchaseReturn saved = purchaseReturnRepository.save(purchaseReturn);

        // StockService's insufficient-stock guard applies: goods already sold on can't be sent back.
        for (PurchaseReturnLine line : saved.getLines()) {
            stockService.applyAdjustmentWithoutLedgerPosting(new StockAdjustmentRequest(
                    line.getProduct().getId(),
                    po.getWarehouse().getId(),
                    AdjustmentType.RETURN_OUT,
                    line.getQuantity(),
                    "Returned to supplier " + saved.getReturnNumber() + " (PO #" + po.getId() + ")"
            ));
        }

        journalService.postPurchaseReturnEntry(saved);
        return toDto(saved);
    }

    private void validateSettlement(PurchaseOrder po, RefundMethod method, BigDecimal total) {
        if (method == RefundMethod.ACCOUNT_CREDIT) {
            if (po.getPaymentType() != PurchasePaymentType.CREDIT) {
                throw new BusinessRuleException("Account credit is only possible on a CREDIT purchase order — this CASH PO "
                        + "must be refunded by the supplier in cash, mobile money or bank transfer");
            }
            BigDecimal owed = balanceOwed(po);
            if (total.compareTo(owed) > 0) {
                throw new BusinessRuleException("Debit note total " + total + " exceeds the " + owed
                        + " still owed to the supplier on PO #" + po.getId() + " — take the difference as a refund in a separate return");
            }
        } else {
            BigDecimal refundable = amountPaid(po).subtract(amountRefunded(po.getId())).setScale(2, RoundingMode.HALF_UP);
            if (total.compareTo(refundable) > 0) {
                throw new BusinessRuleException("Refund of " + total + " exceeds the " + refundable
                        + " paid to the supplier on PO #" + po.getId() + " and not yet refunded"
                        + (po.getPaymentType() == PurchasePaymentType.CREDIT ? " — use ACCOUNT_CREDIT to reduce what is owed instead" : ""));
            }
        }
    }

    // VAT-inclusive value of everything received so far — what JournalService.postPurchaseReceiptEntry
    // credited to Cash (CASH PO) or Accounts Payable (CREDIT PO).
    public BigDecimal receivedInvoiceTotal(PurchaseOrder po) {
        BigDecimal receivedValue = po.getLines().stream()
                .map(l -> l.getQuantityReceived().multiply(l.getUnitCost()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return receivedValue.add(VatConstants.vatOn(receivedValue));
    }

    public BigDecimal amountPaid(PurchaseOrder po) {
        if (po.getPaymentType() == PurchasePaymentType.CASH) {
            return receivedInvoiceTotal(po);
        }
        return supplierPaymentRepository.findByPurchaseOrderIdOrderByPaymentDateDesc(po.getId()).stream()
                .map(SupplierPayment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal amountCredited(Long purchaseOrderId) {
        return purchaseReturnRepository.sumTotalByPurchaseOrderAndMethod(purchaseOrderId, RefundMethod.ACCOUNT_CREDIT);
    }

    public BigDecimal amountRefunded(Long purchaseOrderId) {
        return purchaseReturnRepository.sumTotalByPurchaseOrderAndMethodNot(purchaseOrderId, RefundMethod.ACCOUNT_CREDIT);
    }

    // Payable still outstanding on this PO. Always zero for a CASH PO.
    public BigDecimal balanceOwed(PurchaseOrder po) {
        if (po.getPaymentType() != PurchasePaymentType.CREDIT) return BigDecimal.ZERO;
        return receivedInvoiceTotal(po)
                .subtract(amountPaid(po))
                .subtract(amountCredited(po.getId()))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email).orElse(null);
    }

    private PurchaseReturnDto toDto(PurchaseReturn r) {
        PurchaseOrder po = r.getPurchaseOrder();
        List<PurchaseReturnDto.Line> lines = r.getLines().stream()
                .map(l -> new PurchaseReturnDto.Line(
                        l.getId(), l.getPurchaseOrderLine().getId(), l.getProduct().getId(), l.getProduct().getName(),
                        l.getProduct().getSku(), l.getQuantity(), l.getUnitCost(), l.getLineTotal()))
                .toList();
        return new PurchaseReturnDto(
                r.getId(), r.getReturnNumber(), po.getId(), po.getSupplier().getId(), po.getSupplier().getName(),
                po.getWarehouse().getName(), r.getReturnDate(), r.getRefundMethod(), r.getReason(), lines,
                r.getSubtotal(), r.getVatAmount(), r.getTotalAmount(),
                r.getCreatedBy() != null ? r.getCreatedBy().getFullName() : null,
                r.getCreatedAt()
        );
    }
}
