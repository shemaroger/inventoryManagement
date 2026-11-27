package com.company.tai.stockrequest.service;

import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.common.sequence.DocumentNumberService;
import com.company.tai.inventory.entity.Product;
import com.company.tai.inventory.entity.StockItem;
import com.company.tai.inventory.entity.Warehouse;
import com.company.tai.inventory.repository.ProductRepository;
import com.company.tai.inventory.repository.StockItemRepository;
import com.company.tai.inventory.repository.WarehouseRepository;
import com.company.tai.purchasing.dto.CreatePurchaseOrderRequest;
import com.company.tai.purchasing.dto.PurchaseOrderLineRequest;
import com.company.tai.purchasing.repository.PurchaseOrderRepository;
import com.company.tai.purchasing.service.PurchaseOrderService;
import com.company.tai.reorder.entity.ReorderSuggestion;
import com.company.tai.reorder.entity.ReorderSuggestionStatus;
import com.company.tai.reorder.repository.ReorderSuggestionRepository;
import com.company.tai.stockrequest.dto.ApproveStockRequestRequest;
import com.company.tai.stockrequest.dto.CreatePoFromStockRequestRequest;
import com.company.tai.stockrequest.dto.CreateStockRequestRequest;
import com.company.tai.stockrequest.dto.RejectStockRequestRequest;
import com.company.tai.stockrequest.dto.StockRequestDto;
import com.company.tai.stockrequest.dto.StockRequestGenerationResultDto;
import com.company.tai.stockrequest.dto.UpdateStockRequestRequest;
import com.company.tai.stockrequest.entity.StockRequest;
import com.company.tai.stockrequest.entity.StockRequestLine;
import com.company.tai.stockrequest.entity.StockRequestSource;
import com.company.tai.stockrequest.entity.StockRequestStatus;
import com.company.tai.stockrequest.repository.StockRequestLineRepository;
import com.company.tai.stockrequest.repository.StockRequestRepository;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Stock requests: PENDING -> APPROVED -> ORDERED, or PENDING -> REJECTED / CANCELLED.
 *
 * <p>A product can be on at most one in-flight (PENDING/APPROVED) request per warehouse, so the
 * same shortfall is never ordered twice. Requests answering open reorder suggestions carry a link
 * to them, and close them out (ORDERED / DISMISSED) when the request is ordered or rejected.
 */
@Service
@RequiredArgsConstructor
public class StockRequestService {

    private static final Set<StockRequestStatus> IN_FLIGHT = EnumSet.of(StockRequestStatus.PENDING, StockRequestStatus.APPROVED);

    private final StockRequestRepository stockRequestRepository;
    private final StockRequestLineRepository stockRequestLineRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockItemRepository stockItemRepository;
    private final ReorderSuggestionRepository reorderSuggestionRepository;
    private final PurchaseOrderService purchaseOrderService;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final DocumentNumberService documentNumberService;
    private final UserRepository userRepository;
    private final RestockNotifier restockNotifier;

    // After a request for a product is rejected or cancelled, auto-generation leaves that
    // product/warehouse alone for this long — otherwise the next reorder run (every 6h) would
    // put the same request straight back in front of the approver.
    @Value("${app.stock-requests.rejection-cooldown-days:7}")
    private int rejectionCooldownDays;

    @Transactional(readOnly = true)
    public Page<StockRequestDto> search(StockRequestStatus status, Long warehouseId, String searchText, Pageable pageable) {
        return stockRequestRepository.search(status, warehouseId, searchText, pageable).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public StockRequestDto getById(Long id) {
        return toDto(findOrThrow(id));
    }

    public long countPending() {
        return stockRequestRepository.countByStatus(StockRequestStatus.PENDING);
    }

    @Transactional
    public StockRequestDto create(CreateStockRequestRequest request) {
        Warehouse warehouse = warehouseRepository.findById(request.warehouseId())
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse not found with id: " + request.warehouseId()));
        if (!warehouse.isActive()) {
            throw new BusinessRuleException("Warehouse " + warehouse.getName() + " is inactive");
        }

        StockRequest stockRequest = StockRequest.builder()
                .warehouse(warehouse)
                .source(StockRequestSource.MANUAL)
                .notes(request.notes() != null && !request.notes().isBlank() ? request.notes().trim() : null)
                .requestedBy(currentUser())
                .build();

        Set<Long> seen = new HashSet<>();
        for (CreateStockRequestRequest.Line lineReq : request.lines()) {
            if (!seen.add(lineReq.productId())) {
                throw new BusinessRuleException("Product " + lineReq.productId() + " appears more than once in this request");
            }
            Product product = productRepository.findById(lineReq.productId())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + lineReq.productId()));
            if (!product.isActive()) {
                throw new BusinessRuleException("Product " + product.getSku() + " is inactive and can't be requested");
            }
            ensureNotInFlight(product, warehouse);

            stockRequest.getLines().add(StockRequestLine.builder()
                    .stockRequest(stockRequest)
                    .product(product)
                    .requestedQuantity(lineReq.quantity())
                    // Link the open reorder suggestion for this product/warehouse, if there is one,
                    // so ordering or rejecting this request closes it out.
                    .reorderSuggestion(reorderSuggestionRepository
                            .findByProductIdAndWarehouseIdAndStatus(product.getId(), warehouse.getId(), ReorderSuggestionStatus.OPEN)
                            .orElse(null))
                    .build());
        }

        stockRequest.setRequestNumber(documentNumberService.next(DocumentNumberService.STOCK_REQUEST, "SR-"));
        StockRequest saved = stockRequestRepository.save(stockRequest);
        restockNotifier.requestCreated(saved);
        return toDto(saved);
    }

    /**
     * Edits a request before anyone approves it: change quantities, add or remove products, or
     * reword the notes. Only while PENDING, and only by whoever raised it or an approver. A product
     * removed from the request has its open reorder suggestion dismissed, so the next automatic run
     * doesn't put it straight back.
     */
    @Transactional
    public StockRequestDto update(Long id, UpdateStockRequestRequest request) {
        StockRequest stockRequest = findForUpdate(id);
        requireStatus(stockRequest, StockRequestStatus.PENDING, "edited");
        boolean approver = currentUserHasAnyAuthority("STOCK_REQUEST_APPROVE");
        User me = currentUser();
        boolean requester = me != null && stockRequest.getRequestedBy() != null && stockRequest.getRequestedBy().getId().equals(me.getId());
        if (!approver && !requester) {
            throw new AccessDeniedException("Only the person who raised " + stockRequest.getRequestNumber() + " or an approver can edit it");
        }

        Warehouse warehouse = stockRequest.getWarehouse();
        Map<Long, BigDecimal> wanted = new LinkedHashMap<>();
        for (CreateStockRequestRequest.Line lineReq : request.lines()) {
            if (wanted.put(lineReq.productId(), lineReq.quantity()) != null) {
                throw new BusinessRuleException("Product " + lineReq.productId() + " appears more than once in this request");
            }
        }

        // Remove products no longer wanted.
        var it = stockRequest.getLines().iterator();
        while (it.hasNext()) {
            StockRequestLine line = it.next();
            if (wanted.containsKey(line.getProduct().getId())) continue;
            ReorderSuggestion suggestion = line.getReorderSuggestion();
            if (suggestion != null && suggestion.getStatus() == ReorderSuggestionStatus.OPEN) {
                suggestion.setStatus(ReorderSuggestionStatus.DISMISSED);
                suggestion.setDismissReason("Removed from stock request " + stockRequest.getRequestNumber()
                        + (me != null ? " by " + me.getFullName() : ""));
                suggestion.setResolvedAt(Instant.now());
            }
            it.remove();
        }

        // Update quantities of products kept, add new ones.
        Map<Long, StockRequestLine> existing = stockRequest.getLines().stream()
                .collect(Collectors.toMap(l -> l.getProduct().getId(), Function.identity()));
        for (var entry : wanted.entrySet()) {
            StockRequestLine line = existing.get(entry.getKey());
            if (line != null) {
                line.setRequestedQuantity(entry.getValue());
                continue;
            }
            Product product = productRepository.findById(entry.getKey())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + entry.getKey()));
            if (!product.isActive()) {
                throw new BusinessRuleException("Product " + product.getSku() + " is inactive and can't be requested");
            }
            ensureNotInFlight(product, warehouse);
            stockRequest.getLines().add(StockRequestLine.builder()
                    .stockRequest(stockRequest)
                    .product(product)
                    .requestedQuantity(entry.getValue())
                    .reorderSuggestion(reorderSuggestionRepository
                            .findByProductIdAndWarehouseIdAndStatus(product.getId(), warehouse.getId(), ReorderSuggestionStatus.OPEN)
                            .orElse(null))
                    .build());
        }

        stockRequest.setNotes(request.notes() != null && !request.notes().isBlank() ? request.notes().trim() : null);
        stockRequestRepository.saveAndFlush(stockRequest);
        return toDto(stockRequest);
    }

    @Transactional
    public StockRequestDto approve(Long id, ApproveStockRequestRequest request) {
        StockRequest stockRequest = findForUpdate(id);
        requireStatus(stockRequest, StockRequestStatus.PENDING, "approved");

        Map<Long, StockRequestLine> linesById = stockRequest.getLines().stream()
                .collect(Collectors.toMap(StockRequestLine::getId, Function.identity()));
        Map<Long, BigDecimal> overrides = new LinkedHashMap<>();
        if (request.lines() != null) {
            for (ApproveStockRequestRequest.Line line : request.lines()) {
                if (!linesById.containsKey(line.lineId())) {
                    throw new ResourceNotFoundException("Line " + line.lineId() + " not found on " + stockRequest.getRequestNumber());
                }
                overrides.put(line.lineId(), line.approvedQuantity());
            }
        }

        BigDecimal totalApproved = BigDecimal.ZERO;
        for (StockRequestLine line : stockRequest.getLines()) {
            BigDecimal approved = overrides.getOrDefault(line.getId(), line.getRequestedQuantity());
            line.setApprovedQuantity(approved);
            totalApproved = totalApproved.add(approved);
        }
        if (totalApproved.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessRuleException("Approve at least one line with a quantity above zero — or reject the request instead");
        }

        markReviewed(stockRequest, StockRequestStatus.APPROVED, request.note());
        restockNotifier.requestApproved(stockRequest);
        return toDto(stockRequest);
    }

    @Transactional
    public StockRequestDto reject(Long id, RejectStockRequestRequest request) {
        StockRequest stockRequest = findForUpdate(id);
        requireStatus(stockRequest, StockRequestStatus.PENDING, "rejected");
        markReviewed(stockRequest, StockRequestStatus.REJECTED, request.reason());

        for (StockRequestLine line : stockRequest.getLines()) {
            ReorderSuggestion suggestion = line.getReorderSuggestion();
            if (suggestion != null && suggestion.getStatus() == ReorderSuggestionStatus.OPEN) {
                suggestion.setStatus(ReorderSuggestionStatus.DISMISSED);
                suggestion.setDismissReason("Stock request " + stockRequest.getRequestNumber() + " rejected: " + request.reason().trim());
                suggestion.setResolvedAt(Instant.now());
            }
        }
        restockNotifier.requestRejected(stockRequest);
        return toDto(stockRequest);
    }

    // A pending request can be withdrawn by whoever raised it, or by an approver / purchaser; an
    // approved one (not yet ordered) only by an approver / purchaser.
    @Transactional
    public StockRequestDto cancel(Long id) {
        StockRequest stockRequest = findForUpdate(id);
        if (!IN_FLIGHT.contains(stockRequest.getStatus())) {
            throw new BusinessRuleException(stockRequest.getRequestNumber() + " is " + stockRequest.getStatus() + " and can no longer be cancelled");
        }
        boolean manager = currentUserHasAnyAuthority("STOCK_REQUEST_APPROVE", "PURCHASE_MANAGE");
        User me = currentUser();
        boolean requester = me != null && stockRequest.getRequestedBy() != null && stockRequest.getRequestedBy().getId().equals(me.getId());
        if (!manager && !(requester && stockRequest.getStatus() == StockRequestStatus.PENDING)) {
            throw new AccessDeniedException("Only the requester (while pending), an approver or purchasing can cancel " + stockRequest.getRequestNumber());
        }
        stockRequest.setStatus(StockRequestStatus.CANCELLED);
        return toDto(stockRequest);
    }

    @Transactional
    public StockRequestDto createPurchaseOrder(Long id, CreatePoFromStockRequestRequest request) {
        StockRequest stockRequest = findForUpdate(id);
        requireStatus(stockRequest, StockRequestStatus.APPROVED, "ordered");

        Map<Long, BigDecimal> unitCosts = new LinkedHashMap<>();
        if (request.lines() != null) {
            for (CreatePoFromStockRequestRequest.Line line : request.lines()) unitCosts.put(line.lineId(), line.unitCost());
        }

        List<StockRequestLine> toOrder = stockRequest.getLines().stream()
                .filter(l -> l.getApprovedQuantity() != null && l.getApprovedQuantity().compareTo(BigDecimal.ZERO) > 0)
                .toList();
        List<PurchaseOrderLineRequest> poLines = toOrder.stream()
                .map(l -> new PurchaseOrderLineRequest(l.getProduct().getId(), l.getApprovedQuantity(),
                        unitCosts.getOrDefault(l.getId(), l.getProduct().getCostPrice())))
                .toList();

        String notes = "From stock request " + stockRequest.getRequestNumber()
                + (stockRequest.getNotes() != null ? " — " + stockRequest.getNotes() : "");
        var po = purchaseOrderService.create(new CreatePurchaseOrderRequest(
                request.supplierId(), stockRequest.getWarehouse().getId(), null, notes, request.paymentType(), null, null, poLines));
        var poEntity = purchaseOrderRepository.findById(po.id())
                .orElseThrow(() -> new ResourceNotFoundException("Purchase order not found with id: " + po.id()));

        stockRequest.setPurchaseOrder(poEntity);
        stockRequest.setStatus(StockRequestStatus.ORDERED);
        for (StockRequestLine line : toOrder) {
            ReorderSuggestion suggestion = line.getReorderSuggestion();
            if (suggestion != null && suggestion.getStatus() == ReorderSuggestionStatus.OPEN) {
                suggestion.setStatus(ReorderSuggestionStatus.ORDERED);
                suggestion.setPurchaseOrder(poEntity);
                suggestion.setResolvedAt(Instant.now());
            }
        }
        restockNotifier.requestOrdered(stockRequest, currentUser());
        return toDto(stockRequest);
    }

    /**
     * Auto stock request generation: turns open reorder suggestions into one AUTO request per
     * warehouse, waiting for approval. Skips anything already on an in-flight request and anything
     * rejected/cancelled within the cooldown. Runs after every scheduled reorder evaluation
     * (see ReorderScheduler) and on demand.
     */
    @Transactional
    public StockRequestGenerationResultDto generateFromSuggestions() {
        Instant cooldownStart = Instant.now().minus(rejectionCooldownDays, ChronoUnit.DAYS);

        Map<Warehouse, List<ReorderSuggestion>> byWarehouse = new LinkedHashMap<>();
        for (ReorderSuggestion s : reorderSuggestionRepository.findByStatusOrderByUrgencyScoreDesc(ReorderSuggestionStatus.OPEN)) {
            if (!s.getProduct().isActive() || !s.getWarehouse().isActive()) continue;
            if (isInFlight(s.getProduct(), s.getWarehouse())) continue;
            if (stockRequestLineRepository.wasTurnedDownSince(s.getProduct().getId(), s.getWarehouse().getId(), cooldownStart)) continue;
            byWarehouse.computeIfAbsent(s.getWarehouse(), w -> new ArrayList<>()).add(s);
        }

        List<String> numbers = new ArrayList<>();
        int lineCount = 0;
        for (var entry : byWarehouse.entrySet()) {
            StockRequest stockRequest = StockRequest.builder()
                    .warehouse(entry.getKey())
                    .source(StockRequestSource.AUTO)
                    .notes("Generated from " + entry.getValue().size() + " reorder suggestion(s) — stock at or below reorder level")
                    .build();
            for (ReorderSuggestion s : entry.getValue()) {
                stockRequest.getLines().add(StockRequestLine.builder()
                        .stockRequest(stockRequest)
                        .product(s.getProduct())
                        .requestedQuantity(s.getSuggestedQuantity())
                        .reorderSuggestion(s)
                        .build());
            }
            stockRequest.setRequestNumber(documentNumberService.next(DocumentNumberService.STOCK_REQUEST, "SR-"));
            stockRequestRepository.save(stockRequest);
            restockNotifier.requestCreated(stockRequest);
            numbers.add(stockRequest.getRequestNumber());
            lineCount += entry.getValue().size();
        }
        return new StockRequestGenerationResultDto(numbers.size(), lineCount, numbers);
    }

    private void ensureNotInFlight(Product product, Warehouse warehouse) {
        List<StockRequestLine> existing = stockRequestLineRepository
                .findByProductAndWarehouseAndStatusIn(product.getId(), warehouse.getId(), IN_FLIGHT);
        if (!existing.isEmpty()) {
            StockRequest other = existing.get(0).getStockRequest();
            throw new BusinessRuleException(product.getSku() + " is already requested for " + warehouse.getName()
                    + " on " + other.getRequestNumber() + " (" + other.getStatus() + ")");
        }
    }

    private boolean isInFlight(Product product, Warehouse warehouse) {
        return !stockRequestLineRepository.findByProductAndWarehouseAndStatusIn(product.getId(), warehouse.getId(), IN_FLIGHT).isEmpty();
    }

    private void requireStatus(StockRequest stockRequest, StockRequestStatus required, String action) {
        if (stockRequest.getStatus() != required) {
            throw new BusinessRuleException("Only a " + required + " request can be " + action + " ("
                    + stockRequest.getRequestNumber() + " is " + stockRequest.getStatus() + ")");
        }
    }

    private void markReviewed(StockRequest stockRequest, StockRequestStatus status, String note) {
        stockRequest.setStatus(status);
        stockRequest.setReviewedBy(currentUser());
        stockRequest.setReviewedAt(Instant.now());
        stockRequest.setReviewNote(note != null && !note.isBlank() ? note.trim() : null);
    }

    private StockRequest findOrThrow(Long id) {
        return stockRequestRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Stock request not found with id: " + id));
    }

    // Locked so two reviewers can't both act on the same pending request.
    private StockRequest findForUpdate(Long id) {
        return stockRequestRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Stock request not found with id: " + id));
    }

    private User currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return null; // scheduled auto-generation
        return userRepository.findByEmail(auth.getName()).orElse(null);
    }

    private boolean currentUserHasAnyAuthority(String... authorities) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return false;
        Set<String> wanted = Set.of(authorities);
        return auth.getAuthorities().stream().anyMatch(a -> wanted.contains(a.getAuthority()));
    }

    private StockRequestDto toDto(StockRequest r) {
        Long warehouseId = r.getWarehouse().getId();
        List<StockRequestDto.Line> lines = r.getLines().stream()
                .map(l -> new StockRequestDto.Line(
                        l.getId(), l.getProduct().getId(), l.getProduct().getName(), l.getProduct().getSku(),
                        l.getRequestedQuantity(), l.getApprovedQuantity(),
                        stockItemRepository.findByProductIdAndWarehouseId(l.getProduct().getId(), warehouseId)
                                .map(StockItem::getQuantity).orElse(BigDecimal.ZERO),
                        l.getProduct().getReorderLevel(),
                        l.getProduct().getCostPrice(),
                        l.getReorderSuggestion() != null ? l.getReorderSuggestion().getId() : null))
                .toList();
        return new StockRequestDto(
                r.getId(), r.getRequestNumber(), warehouseId, r.getWarehouse().getName(),
                r.getStatus(), r.getSource(), r.getNotes(), lines,
                r.getRequestedBy() != null ? r.getRequestedBy().getId() : null,
                r.getRequestedBy() != null ? r.getRequestedBy().getFullName() : null,
                r.getReviewedBy() != null ? r.getReviewedBy().getFullName() : null,
                r.getReviewedAt(), r.getReviewNote(),
                r.getPurchaseOrder() != null ? r.getPurchaseOrder().getId() : null,
                r.getCreatedAt(), r.getUpdatedAt()
        );
    }
}
