package com.company.tai.inventory.service;

import com.company.tai.accounting.service.JournalService;
import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.inventory.dto.StockAdjustmentDto;
import com.company.tai.inventory.dto.StockAdjustmentRequest;
import com.company.tai.inventory.dto.StockItemDto;
import com.company.tai.inventory.dto.StockTransferRequest;
import com.company.tai.inventory.dto.StockTransferResult;
import com.company.tai.inventory.entity.*;
import com.company.tai.inventory.event.StockLevelChangedEvent;
import com.company.tai.inventory.repository.*;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class StockService {

    private static final Set<AdjustmentType> INCREASING_TYPES =
            Set.of(AdjustmentType.INCREASE, AdjustmentType.TRANSFER_IN, AdjustmentType.RECOUNT, AdjustmentType.RETURN_IN);

    private final StockItemRepository stockItemRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final UserRepository userRepository;
    private final JournalService journalService;
    private final ApplicationEventPublisher events;

    public List<StockItemDto> getStockForWarehouse(Long warehouseId) {
        return stockItemRepository.findByWarehouseId(warehouseId).stream().map(this::toDto).toList();
    }

    public List<StockItemDto> getStockForProduct(Long productId) {
        return stockItemRepository.findByProductId(productId).stream().map(this::toDto).toList();
    }

    public List<StockItemDto> getLowStock() {
        return stockItemRepository.findLowStock().stream().map(this::toDto).toList();
    }

    public Page<StockAdjustmentDto> searchAdjustments(Long productId, Long warehouseId, Pageable pageable) {
        return stockAdjustmentRepository.search(productId, warehouseId, pageable).map(this::toAdjustmentDto);
    }

    // The public path — used by POST /api/stock/adjustments and anywhere else calling this
    // without already handling the accounting effect itself. Auto-posts to the ledger.
    @Transactional
    public StockItemDto applyAdjustment(StockAdjustmentRequest request) {
        if (request.adjustmentType() == AdjustmentType.RETURN_IN || request.adjustmentType() == AdjustmentType.RETURN_OUT) {
            throw new BusinessRuleException("Returns must be recorded as a customer or supplier return, not as a manual stock adjustment");
        }
        AdjustmentResult result = recordAdjustment(request);
        journalService.postStockAdjustmentEntry(result.adjustment());
        return toDto(result.stockItem());
    }

    // Used by SaleService.complete() and PurchaseOrderService.receive(), which already post
    // their own richer compound journal entries (revenue/COGS/VAT, Inventory/Accounts Payable)
    // covering the exact same stock movement — auto-posting here too would double it.
    @Transactional
    public StockItemDto applyAdjustmentWithoutLedgerPosting(StockAdjustmentRequest request) {
        return toDto(recordAdjustment(request).stockItem());
    }

    private AdjustmentResult recordAdjustment(StockAdjustmentRequest request) {
        Product product = productRepository.findById(request.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + request.productId()));
        Warehouse warehouse = warehouseRepository.findById(request.warehouseId())
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse not found with id: " + request.warehouseId()));

        return recordAdjustment(product, warehouse, request.adjustmentType(), request.quantity(), request.reason());
    }

    @Transactional
    public StockTransferResult transfer(StockTransferRequest request) {
        if (request.sourceWarehouseId().equals(request.destinationWarehouseId())) {
            throw new BusinessRuleException("Source and destination warehouse must be different");
        }

        Product product = productRepository.findById(request.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + request.productId()));
        Warehouse source = warehouseRepository.findById(request.sourceWarehouseId())
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse not found with id: " + request.sourceWarehouseId()));
        Warehouse destination = warehouseRepository.findById(request.destinationWarehouseId())
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse not found with id: " + request.destinationWarehouseId()));

        StockItem sourceItem = recordAdjustment(product, source, AdjustmentType.TRANSFER_OUT, request.quantity(), request.reason()).stockItem();
        StockItem destinationItem = recordAdjustment(product, destination, AdjustmentType.TRANSFER_IN, request.quantity(), request.reason()).stockItem();

        return new StockTransferResult(toDto(sourceItem), toDto(destinationItem));
    }

    private record AdjustmentResult(StockItem stockItem, StockAdjustment adjustment) {}

    // Shared by single adjustments and transfers (a transfer is just a paired OUT+IN,
    // both going through this same insufficient-stock check and audit-record write,
    // inside one @Transactional method so both sides commit or neither does).
    private AdjustmentResult recordAdjustment(Product product, Warehouse warehouse, AdjustmentType type, BigDecimal quantity, String reason) {
        StockItem stockItem = stockItemRepository.findForUpdate(product.getId(), warehouse.getId())
                .orElseGet(() -> StockItem.builder()
                        .product(product)
                        .warehouse(warehouse)
                        .quantity(BigDecimal.ZERO)
                        .build());

        BigDecimal previousQuantity = stockItem.getQuantity();
        BigDecimal newQuantity;
        // What the adjustment record keeps: the amount moved. For a recount it is the signed
        // difference found (+ stock found, − stock missing), so history, analytics and the
        // ledger all see the real change rather than the counted total.
        BigDecimal recordedQuantity = quantity;
        if (type == AdjustmentType.RECOUNT) {
            newQuantity = quantity;
            recordedQuantity = quantity.subtract(previousQuantity);
            if (recordedQuantity.signum() == 0) {
                throw new BusinessRuleException("The count matches the system (" + previousQuantity.stripTrailingZeros().toPlainString()
                        + " in " + warehouse.getName() + ") — nothing to adjust");
            }
            String counted = "Counted " + quantity.stripTrailingZeros().toPlainString()
                    + " (system had " + previousQuantity.stripTrailingZeros().toPlainString() + ")";
            reason = reason != null && !reason.isBlank() ? counted + ": " + reason.trim() : counted;
        } else {
            if (quantity.signum() <= 0) {
                throw new BusinessRuleException("Enter a quantity greater than zero");
            }
            newQuantity = INCREASING_TYPES.contains(type)
                    ? previousQuantity.add(quantity)
                    : previousQuantity.subtract(quantity);
        }

        if (newQuantity.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException(
                    "Insufficient stock: cannot reduce quantity below zero for product " + product.getSku()
                            + " in warehouse " + warehouse.getName());
        }

        stockItem.setQuantity(newQuantity);
        stockItemRepository.save(stockItem);
        // Reorder automation picks this up after commit (see ReorderAutomation).
        events.publishEvent(new StockLevelChangedEvent(
                product.getId(), warehouse.getId(), previousQuantity, newQuantity, product.getReorderLevel()));

        StockAdjustment adjustment = StockAdjustment.builder()
                .product(product)
                .warehouse(warehouse)
                .adjustmentType(type)
                .quantity(recordedQuantity)
                .reason(reason)
                .performedBy(currentUser())
                .build();
        stockAdjustmentRepository.save(adjustment);

        return new AdjustmentResult(stockItem, adjustment);
    }

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email).orElse(null);
    }

    private StockItemDto toDto(StockItem si) {
        return new StockItemDto(
                si.getId(),
                si.getProduct().getId(), si.getProduct().getName(),
                si.getWarehouse().getId(), si.getWarehouse().getName(),
                si.getQuantity()
        );
    }

    private StockAdjustmentDto toAdjustmentDto(StockAdjustment sa) {
        return new StockAdjustmentDto(
                sa.getId(),
                sa.getProduct().getId(), sa.getProduct().getName(),
                sa.getWarehouse().getId(), sa.getWarehouse().getName(),
                sa.getAdjustmentType(), sa.getQuantity(), sa.getReason(),
                sa.getPerformedBy() != null ? sa.getPerformedBy().getFullName() : null,
                sa.getCreatedAt()
        );
    }
}
