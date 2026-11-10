package com.company.tai.stockrequest.service;

import com.company.tai.inventory.entity.Product;
import com.company.tai.inventory.entity.StockItem;
import com.company.tai.inventory.entity.Warehouse;
import com.company.tai.inventory.repository.ProductRepository;
import com.company.tai.inventory.repository.StockItemRepository;
import com.company.tai.inventory.repository.WarehouseRepository;
import com.company.tai.notification.dto.NotificationMessage;
import com.company.tai.notification.entity.NotificationSeverity;
import com.company.tai.notification.entity.NotificationType;
import com.company.tai.notification.service.NotificationService;
import com.company.tai.stockrequest.entity.StockRequest;
import com.company.tai.stockrequest.entity.StockRequestLine;
import com.company.tai.stockrequest.entity.StockRequestSource;
import com.company.tai.stockrequest.repository.StockRequestLineRepository;
import com.company.tai.stockrequest.entity.StockRequestStatus;
import com.company.tai.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Tells the right people about each step of restocking, in the app and by email:
 * out of stock → request needs approval → approved (ready to order) / rejected → ordered.
 * Recipients are chosen by permission, so they follow whatever roles the business sets up.
 */
@Component
@RequiredArgsConstructor
public class RestockNotifier {

    private static final Set<String> APPROVERS = Set.of("STOCK_REQUEST_APPROVE");
    private static final Set<String> PURCHASERS = Set.of("PURCHASE_MANAGE");
    private static final Set<String> STOCK_WATCHERS = Set.of("STOCK_REQUEST_APPROVE", "PURCHASE_MANAGE", "STOCK_ADJUST");
    private static final int MAX_LINES_LISTED = 6;

    private final NotificationService notificationService;
    private final StockItemRepository stockItemRepository;
    private final StockRequestLineRepository stockRequestLineRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;

    @Transactional
    public void outOfStock(Long productId, Long warehouseId) {
        Product product = productRepository.findById(productId).orElse(null);
        Warehouse warehouse = warehouseRepository.findById(warehouseId).orElse(null);
        if (product == null || warehouse == null || !product.isActive()) return;

        var inFlight = stockRequestLineRepository.findByProductAndWarehouseAndStatusIn(
                productId, warehouseId, EnumSet.of(StockRequestStatus.PENDING, StockRequestStatus.APPROVED));
        String next = inFlight.isEmpty()
                ? "Tai is raising a stock request for it automatically."
                : "Stock request " + inFlight.get(0).getStockRequest().getRequestNumber() + " is already "
                        + inFlight.get(0).getStockRequest().getStatus().name().toLowerCase() + " for it.";

        notificationService.send(notificationService.usersWithAnyPermission(STOCK_WATCHERS, null), new NotificationMessage(
                NotificationType.OUT_OF_STOCK, NotificationSeverity.CRITICAL,
                "Out of stock: " + product.getName() + " in " + warehouse.getName(),
                product.getName() + " (" + product.getSku() + ") has run out in " + warehouse.getName()
                        + ". Sales of it from this warehouse will be refused until it is restocked.\n" + next,
                "/reorders", true));
    }

    @Transactional
    public void requestCreated(StockRequest request) {
        boolean auto = request.getSource() == StockRequestSource.AUTO;
        int count = request.getLines().size();
        String title = request.getRequestNumber() + " needs approval — " + count + " product" + (count == 1 ? "" : "s")
                + " for " + request.getWarehouse().getName();
        String intro = auto
                ? "Stock fell to or below the reorder level, so Tai raised this request automatically."
                : nameOf(request.getRequestedBy()) + " raised this request.";

        notificationService.send(notificationService.usersWithAnyPermission(APPROVERS, request.getRequestedBy()),
                new NotificationMessage(NotificationType.STOCK_REQUEST_CREATED, NotificationSeverity.WARNING, title,
                        intro + "\n\n" + describeLines(request, false) + "\n\nPlease approve or reject it.",
                        link(request), true));
    }

    @Transactional
    public void requestApproved(StockRequest request) {
        List<User> recipients = new ArrayList<>(notificationService.usersWithAnyPermission(PURCHASERS, request.getReviewedBy()));
        if (request.getRequestedBy() != null && !same(request.getRequestedBy(), request.getReviewedBy())) {
            recipients.add(request.getRequestedBy());
        }
        notificationService.send(recipients, new NotificationMessage(
                NotificationType.STOCK_REQUEST_APPROVED, NotificationSeverity.SUCCESS,
                request.getRequestNumber() + " approved — ready to order",
                nameOf(request.getReviewedBy()) + " approved the request for " + request.getWarehouse().getName() + ".\n\n"
                        + describeLines(request, true) + noteLine(request.getReviewNote())
                        + "\n\nNext: choose a supplier and create the purchase order.",
                link(request), true));
    }

    @Transactional
    public void requestRejected(StockRequest request) {
        if (request.getRequestedBy() == null || same(request.getRequestedBy(), request.getReviewedBy())) return;
        notificationService.send(List.of(request.getRequestedBy()), new NotificationMessage(
                NotificationType.STOCK_REQUEST_REJECTED, NotificationSeverity.INFO,
                request.getRequestNumber() + " was rejected",
                nameOf(request.getReviewedBy()) + " rejected your request for " + request.getWarehouse().getName() + "."
                        + noteLine(request.getReviewNote()),
                link(request), true));
    }

    @Transactional
    public void requestOrdered(StockRequest request, User orderedBy) {
        if (request.getRequestedBy() == null || same(request.getRequestedBy(), orderedBy)) return;
        Long poId = request.getPurchaseOrder() != null ? request.getPurchaseOrder().getId() : null;
        notificationService.send(List.of(request.getRequestedBy()), new NotificationMessage(
                NotificationType.STOCK_REQUEST_ORDERED, NotificationSeverity.SUCCESS,
                request.getRequestNumber() + " ordered" + (poId != null ? " — purchase order #" + poId : ""),
                nameOf(orderedBy) + " created a purchase order for your request. The goods will be added to "
                        + request.getWarehouse().getName() + " when they are received.",
                poId != null ? "/purchase-orders/" + poId : link(request), true));
    }

    private String describeLines(StockRequest request, boolean approved) {
        StringBuilder sb = new StringBuilder();
        List<StockRequestLine> lines = request.getLines();
        int shown = 0;
        for (StockRequestLine line : lines) {
            BigDecimal qty = approved ? line.getApprovedQuantity() : line.getRequestedQuantity();
            if (approved && (qty == null || qty.signum() <= 0)) continue;
            if (shown == MAX_LINES_LISTED) {
                sb.append("…and ").append(lines.size() - shown).append(" more");
                break;
            }
            Product p = line.getProduct();
            BigDecimal onHand = stockItemRepository.findByProductIdAndWarehouseId(p.getId(), request.getWarehouse().getId())
                    .map(StockItem::getQuantity).orElse(BigDecimal.ZERO);
            sb.append("• ").append(p.getName()).append(" (").append(p.getSku()).append("): ")
                    .append(plain(onHand)).append(" in stock, reorder level ").append(plain(p.getReorderLevel()))
                    .append(" — ").append(approved ? "approved " : "requesting ").append(plain(qty)).append("\n");
            shown++;
        }
        return sb.toString().stripTrailing();
    }

    private static String noteLine(String note) {
        return note == null || note.isBlank() ? "" : "\n\nNote: " + note;
    }

    private static String link(StockRequest request) {
        return "/stock-requests/" + request.getId();
    }

    private static String nameOf(User user) {
        return user != null && user.getFullName() != null ? user.getFullName() : "Someone";
    }

    private static boolean same(User a, User b) {
        return a != null && b != null && a.getId().equals(b.getId());
    }

    private static String plain(BigDecimal n) {
        return n == null ? "0" : n.stripTrailingZeros().toPlainString();
    }
}
