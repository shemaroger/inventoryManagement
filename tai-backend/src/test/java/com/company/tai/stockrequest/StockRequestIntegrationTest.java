package com.company.tai.stockrequest;

import com.company.tai.accounting.entity.JournalSourceType;
import com.company.tai.accounting.repository.JournalEntryRepository;
import com.company.tai.inventory.repository.ProductRepository;
import com.company.tai.inventory.repository.StockAdjustmentRepository;
import com.company.tai.inventory.repository.StockItemRepository;
import com.company.tai.inventory.repository.WarehouseRepository;
import com.company.tai.purchasing.repository.PurchaseOrderRepository;
import com.company.tai.purchasing.repository.SupplierRepository;
import com.company.tai.reorder.entity.ReorderSuggestion;
import com.company.tai.reorder.entity.ReorderSuggestionStatus;
import com.company.tai.reorder.repository.ReorderSuggestionRepository;
import com.company.tai.stockrequest.repository.StockRequestRepository;
import com.company.tai.user.entity.Role;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.RoleRepository;
import com.company.tai.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Stock request workflow (raise -> approve/reject/cancel -> purchase order) and auto-generation
 * from reorder suggestions, against the dev Postgres database. Uses its own warehouse and
 * products so auto-generation and rejections never touch real reorder suggestions; everything
 * created here is removed in {@link #cleanup()}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StockRequestIntegrationTest {

    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private StockRequestRepository stockRequestRepository;
    @Autowired private ReorderSuggestionRepository reorderSuggestionRepository;
    @Autowired private PurchaseOrderRepository purchaseOrderRepository;
    @Autowired private SupplierRepository supplierRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private WarehouseRepository warehouseRepository;
    @Autowired private StockItemRepository stockItemRepository;
    @Autowired private StockAdjustmentRepository stockAdjustmentRepository;
    @Autowired private JournalEntryRepository journalEntryRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private static final long TS = System.currentTimeMillis() / 1000;
    private static final String ADMIN_EMAIL = "sreq-e2e-admin-" + TS + "@tai.local";
    private static final String MANAGER_EMAIL = "sreq-e2e-mgr-" + TS + "@tai.local";
    private static final String STAFF_EMAIL = "sreq-e2e-staff-" + TS + "@tai.local";
    private static final String STAFF2_EMAIL = "sreq-e2e-staff2-" + TS + "@tai.local";

    private static String adminToken;
    private static String managerToken;
    private static String staffToken;
    private static String staff2Token;

    private static Long warehouseId;
    private static Long lowStockProductId;   // stock 2, reorder level 10 -> gets a reorder suggestion
    private static Long productBId;
    private static Long productCId;
    private static Long supplierId;

    private static Long orderedRequestId;
    private static Long autoRequestId;
    private static final List<Long> requestIds = new ArrayList<>();
    private static final List<Long> purchaseOrderIds = new ArrayList<>();

    @AfterAll
    void cleanup() {
        // Generation may also have raised AUTO requests for real warehouses' open suggestions; those
        // were never approved or rejected, so deleting them leaves the suggestions as they were.
        // Each request also notified approvers / purchasers (who may include real accounts).
        requestIds.forEach(id -> jdbc.update("DELETE FROM notifications WHERE link = ?", "/stock-requests/" + id));
        purchaseOrderIds.forEach(id -> jdbc.update("DELETE FROM notifications WHERE link = ?", "/purchase-orders/" + id));
        requestIds.forEach(id -> stockRequestRepository.findById(id).ifPresent(stockRequestRepository::delete));
        List<Long> productIds = List.of(lowStockProductId, productBId, productCId);
        reorderSuggestionRepository.findAll().stream()
                .filter(s -> productIds.contains(s.getProduct().getId()))
                .forEach(reorderSuggestionRepository::delete);
        purchaseOrderIds.forEach(id -> purchaseOrderRepository.findById(id).ifPresent(purchaseOrderRepository::delete));
        var adjustments = stockAdjustmentRepository.findByWarehouseIdOrderByCreatedAtDesc(warehouseId);
        Set<Long> adjustmentIds = new HashSet<>();
        adjustments.forEach(a -> adjustmentIds.add(a.getId()));
        journalEntryRepository.findAll().stream()
                .filter(je -> je.getSourceType() == JournalSourceType.ADJUSTMENT && adjustmentIds.contains(je.getSourceId()))
                .forEach(journalEntryRepository::delete);
        stockAdjustmentRepository.deleteAll(adjustments);
        stockItemRepository.deleteAll(stockItemRepository.findByWarehouseId(warehouseId));
        productIds.forEach(id -> productRepository.findById(id).ifPresent(productRepository::delete));
        warehouseRepository.findById(warehouseId).ifPresent(warehouseRepository::delete);
        supplierRepository.findById(supplierId).ifPresent(supplierRepository::delete);
        for (String email : List.of(ADMIN_EMAIL, MANAGER_EMAIL, STAFF_EMAIL, STAFF2_EMAIL)) {
            userRepository.findByEmail(email).ifPresent(u -> { u.setActive(false); userRepository.save(u); });
        }
    }

    @Test
    @Order(1)
    void setup() throws Exception {
        adminToken = registerAndLogin(ADMIN_EMAIL, "ADMIN");
        managerToken = registerAndLogin(MANAGER_EMAIL, "MANAGER");
        // Storekeepers raise stock requests.
        staffToken = registerAndLogin(STAFF_EMAIL, "STOREKEEPER");
        staff2Token = registerAndLogin(STAFF2_EMAIL, "STOREKEEPER");

        warehouseId = data(postAs("/api/warehouses", adminToken, "{\"name\":\"sreq-wh-" + TS + "\"}")).at("/id").asLong();
        lowStockProductId = createProduct("A", 10, 50);
        productBId = createProduct("B", 5, 20);
        productCId = createProduct("C", 5, 30);
        supplierId = data(postAs("/api/suppliers", adminToken, "{\"name\":\"sreq-supp-" + TS + "\"}")).at("/id").asLong();

        postAs("/api/stock/adjustments", adminToken, "{\"productId\":" + lowStockProductId + ",\"warehouseId\":" + warehouseId
                + ",\"adjustmentType\":\"INCREASE\",\"quantity\":2,\"reason\":\"seed\"}").andExpect(status().isOk());
    }

    // ---------- raising a request ----------

    @Test
    @Order(10)
    void create_validation() throws Exception {
        mockMvc.perform(post("/api/stock-requests").contentType(MediaType.APPLICATION_JSON).content(requestJson(productBId, 1)))
                .andExpect(status().isUnauthorized());
        postAs("/api/stock-requests", staffToken, "{\"warehouseId\":" + warehouseId + ",\"lines\":[]}").andExpect(status().isBadRequest());
        postAs("/api/stock-requests", staffToken, requestJson(productBId, 0)).andExpect(status().isBadRequest());
        postAs("/api/stock-requests", staffToken, requestJson(999999999L, 1)).andExpect(status().isNotFound());
        postAs("/api/stock-requests", staffToken, "{\"warehouseId\":999999999,\"lines\":[{\"productId\":" + productBId + ",\"quantity\":1}]}")
                .andExpect(status().isNotFound());
        postAs("/api/stock-requests", staffToken, "{\"warehouseId\":" + warehouseId + ",\"lines\":["
                + "{\"productId\":" + productBId + ",\"quantity\":1},{\"productId\":" + productBId + ",\"quantity\":2}]}")
                .andExpect(status().isConflict());
    }

    @Test
    @Order(11)
    void create_byStorekeeper_isPending_andSameProductCannotBeRequestedTwice() throws Exception {
        JsonNode created = data(postAs("/api/stock-requests", staffToken, requestJson(productBId, 8)));
        orderedRequestId = created.at("/id").asLong();
        requestIds.add(orderedRequestId);
        assertTrue(created.at("/requestNumber").asText().matches("SR-\\d{6}"));
        assertEquals("PENDING", created.at("/status").asText());
        assertEquals("MANUAL", created.at("/source").asText());
        assertEquals("Sreq E2E", created.at("/requestedByName").asText());
        assertEquals(0, BigDecimal.ZERO.compareTo(dec(created, "/lines/0/currentStock")));
        assertTrue(created.at("/lines/0/approvedQuantity").isNull());

        postAs("/api/stock-requests", managerToken, requestJson(productBId, 3)).andExpect(status().isConflict());
    }

    // ---------- editing before approval ----------

    @Test
    @Order(15)
    void edit_whilePending_byRequesterOrApprover() throws Exception {
        String url = "/api/stock-requests/" + orderedRequestId;
        String twoLines = "{\"notes\":\"Need more\",\"lines\":[{\"productId\":" + productBId + ",\"quantity\":10},"
                + "{\"productId\":" + productCId + ",\"quantity\":3}]}";
        putAs(url, staff2Token, twoLines).andExpect(status().isForbidden());   // another storekeeper
        putAs(url, managerToken, twoLines).andExpect(status().isForbidden());  // can raise, can't approve
        putAs(url, staffToken, "{\"lines\":[]}").andExpect(status().isBadRequest());
        putAs(url, staffToken, "{\"lines\":[{\"productId\":" + productBId + ",\"quantity\":1},{\"productId\":" + productBId + ",\"quantity\":2}]}")
                .andExpect(status().isConflict());

        JsonNode edited = data(putAs(url, staffToken, twoLines));
        assertEquals("PENDING", edited.at("/status").asText());
        assertEquals("Need more", edited.at("/notes").asText());
        assertEquals(2, edited.at("/lines").size());
        assertEquals(0, new BigDecimal("10").compareTo(dec(edited, "/lines/0/requestedQuantity")));
        assertEquals(productCId.longValue(), edited.at("/lines/1/productId").asLong());
        // C is now in flight on this request.
        postAs("/api/stock-requests", staff2Token, requestJson(productCId, 1)).andExpect(status().isConflict());

        // The approver trims it back before approving: C removed, B back to 8.
        JsonNode trimmed = data(putAs(url, adminToken, requestJson(productBId, 8)));
        assertEquals(1, trimmed.at("/lines").size());
        assertEquals(0, new BigDecimal("8").compareTo(dec(trimmed, "/lines/0/requestedQuantity")));
        assertEquals("E2E", trimmed.at("/notes").asText());
    }

    // ---------- approving ----------

    @Test
    @Order(20)
    void approve_onlyAdmin_andNeedsSomethingApproved() throws Exception {
        long lineId = data(getAs("/api/stock-requests/" + orderedRequestId, adminToken)).at("/lines/0/id").asLong();
        postAs("/api/stock-requests/" + orderedRequestId + "/approve", staffToken, "{}").andExpect(status().isForbidden());
        postAs("/api/stock-requests/" + orderedRequestId + "/approve", managerToken, "{}").andExpect(status().isForbidden());
        postAs("/api/stock-requests/" + orderedRequestId + "/approve", adminToken,
                "{\"lines\":[{\"lineId\":" + lineId + ",\"approvedQuantity\":0}]}").andExpect(status().isConflict());
        postAs("/api/stock-requests/" + orderedRequestId + "/approve", adminToken,
                "{\"lines\":[{\"lineId\":999999999,\"approvedQuantity\":1}]}").andExpect(status().isNotFound());
        assertEquals("PENDING", data(getAs("/api/stock-requests/" + orderedRequestId, adminToken)).at("/status").asText());
    }

    @Test
    @Order(21)
    void approve_withReducedQuantity() throws Exception {
        long lineId = data(getAs("/api/stock-requests/" + orderedRequestId, adminToken)).at("/lines/0/id").asLong();
        JsonNode approved = data(postAs("/api/stock-requests/" + orderedRequestId + "/approve", adminToken,
                "{\"note\":\"6 is enough for now\",\"lines\":[{\"lineId\":" + lineId + ",\"approvedQuantity\":6}]}"));
        assertEquals("APPROVED", approved.at("/status").asText());
        assertEquals(0, new BigDecimal("6").compareTo(dec(approved, "/lines/0/approvedQuantity")));
        assertEquals("6 is enough for now", approved.at("/reviewNote").asText());
        assertNotNull(approved.at("/reviewedAt").asText());

        postAs("/api/stock-requests/" + orderedRequestId + "/approve", adminToken, "{}").andExpect(status().isConflict());
        postAs("/api/stock-requests/" + orderedRequestId + "/reject", adminToken, "{\"reason\":\"x\"}").andExpect(status().isConflict());
        // Still in flight while approved.
        postAs("/api/stock-requests", staffToken, requestJson(productBId, 1)).andExpect(status().isConflict());
        // Approved requests can no longer be edited.
        putAs("/api/stock-requests/" + orderedRequestId, adminToken, requestJson(productBId, 9)).andExpect(status().isConflict());
    }

    // ---------- ordering ----------

    @Test
    @Order(30)
    void createPo_fromApprovedRequest() throws Exception {
        postAs("/api/stock-requests/" + orderedRequestId + "/create-po", staffToken, "{\"supplierId\":" + supplierId + "}")
                .andExpect(status().isForbidden());

        long lineId = data(getAs("/api/stock-requests/" + orderedRequestId, adminToken)).at("/lines/0/id").asLong();
        JsonNode ordered = data(postAs("/api/stock-requests/" + orderedRequestId + "/create-po", managerToken,
                "{\"supplierId\":" + supplierId + ",\"paymentType\":\"CASH\",\"lines\":[{\"lineId\":" + lineId + ",\"unitCost\":25}]}"));
        assertEquals("ORDERED", ordered.at("/status").asText());
        long poId = ordered.at("/purchaseOrderId").asLong();
        purchaseOrderIds.add(poId);

        JsonNode po = data(getAs("/api/purchase-orders/" + poId, adminToken));
        assertEquals("DRAFT", po.at("/status").asText());
        assertEquals("CASH", po.at("/paymentType").asText());
        assertEquals(warehouseId.longValue(), po.at("/warehouseId").asLong());
        assertEquals(0, new BigDecimal("6").compareTo(dec(po, "/lines/0/quantityOrdered")));
        assertEquals(0, new BigDecimal("25").compareTo(dec(po, "/lines/0/unitCost")));
        assertTrue(po.at("/notes").asText().contains(ordered.at("/requestNumber").asText()));

        postAs("/api/stock-requests/" + orderedRequestId + "/create-po", adminToken, "{\"supplierId\":" + supplierId + "}")
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/stock-requests/" + orderedRequestId + "/cancel").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    // ---------- cancelling and rejecting ----------

    @Test
    @Order(40)
    void cancel_onlyByRequesterOrManager() throws Exception {
        // Ordered, so no longer in flight: B can be requested again.
        long id = data(postAs("/api/stock-requests", staffToken, requestJson(productBId, 2))).at("/id").asLong();
        requestIds.add(id);
        postAs("/api/stock-requests/" + id + "/cancel", staff2Token, "").andExpect(status().isForbidden());
        JsonNode cancelled = data(postAs("/api/stock-requests/" + id + "/cancel", staffToken, ""));
        assertEquals("CANCELLED", cancelled.at("/status").asText());
        postAs("/api/stock-requests/" + id + "/cancel", staffToken, "").andExpect(status().isConflict());
    }

    @Test
    @Order(41)
    void reject_requiresReason() throws Exception {
        long id = data(postAs("/api/stock-requests", staffToken, requestJson(productCId, 4))).at("/id").asLong();
        requestIds.add(id);
        postAs("/api/stock-requests/" + id + "/reject", adminToken, "{}").andExpect(status().isBadRequest());
        postAs("/api/stock-requests/" + id + "/reject", managerToken, "{\"reason\":\"x\"}").andExpect(status().isForbidden());
        JsonNode rejected = data(postAs("/api/stock-requests/" + id + "/reject", adminToken, "{\"reason\":\"Overstocked at main store\"}"));
        assertEquals("REJECTED", rejected.at("/status").asText());
        assertEquals("Overstocked at main store", rejected.at("/reviewNote").asText());
    }

    // ---------- auto generation from reorder suggestions ----------

    @Test
    @Order(50)
    void generate_turnsOpenSuggestionIntoAutoRequest_once() throws Exception {
        postAs("/api/reorder-suggestions/refresh", adminToken, "").andExpect(status().isOk());
        ReorderSuggestion suggestion = openSuggestionFor(lowStockProductId);

        postAs("/api/stock-requests/generate", staffToken, "").andExpect(status().isForbidden());
        JsonNode result = data(postAs("/api/stock-requests/generate", managerToken, ""));
        JsonNode autoRequest = trackGenerated(result).stream()
                .filter(r -> r.at("/warehouseId").asLong() == warehouseId)
                .findFirst().orElseThrow(() -> new AssertionError("No AUTO request for the test warehouse"));
        autoRequestId = autoRequest.at("/id").asLong();
        assertEquals("AUTO", autoRequest.at("/source").asText());
        assertEquals("PENDING", autoRequest.at("/status").asText());
        assertEquals(1, autoRequest.at("/lines").size());
        assertEquals(lowStockProductId.longValue(), autoRequest.at("/lines/0/productId").asLong());
        assertEquals(suggestion.getId().longValue(), autoRequest.at("/lines/0/reorderSuggestionId").asLong());
        assertEquals(0, suggestion.getSuggestedQuantity().compareTo(dec(autoRequest, "/lines/0/requestedQuantity")));
        assertTrue(autoRequest.at("/requestedByName").isNull());

        // Already in flight: generating again must not request it a second time.
        JsonNode again = data(postAs("/api/stock-requests/generate", adminToken, ""));
        assertFalse(trackGenerated(again).stream().anyMatch(r -> r.at("/warehouseId").asLong() == warehouseId));
    }

    @Test
    @Order(51)
    void rejectingAutoRequest_dismissesSuggestion_andCooldownBlocksRegeneration() throws Exception {
        JsonNode rejected = data(postAs("/api/stock-requests/" + autoRequestId + "/reject", adminToken, "{\"reason\":\"Discontinuing this line\"}"));
        long suggestionId = rejected.at("/lines/0/reorderSuggestionId").asLong();
        ReorderSuggestion dismissed = reorderSuggestionRepository.findById(suggestionId).orElseThrow();
        assertEquals(ReorderSuggestionStatus.DISMISSED, dismissed.getStatus());
        assertTrue(dismissed.getDismissReason().contains(rejected.at("/requestNumber").asText()));

        // Stock is still low, so the next evaluation opens a fresh suggestion...
        postAs("/api/reorder-suggestions/refresh", adminToken, "").andExpect(status().isOk());
        openSuggestionFor(lowStockProductId);
        // ...but auto-generation leaves it alone during the rejection cooldown.
        JsonNode result = data(postAs("/api/stock-requests/generate", adminToken, ""));
        assertFalse(trackGenerated(result).stream().anyMatch(r -> r.at("/warehouseId").asLong() == warehouseId));
    }

    @Test
    @Order(52)
    void manualRequest_linksOpenSuggestion_andOrderingClosesIt() throws Exception {
        ReorderSuggestion suggestion = openSuggestionFor(lowStockProductId);
        JsonNode created = data(postAs("/api/stock-requests", staffToken, requestJson(lowStockProductId, 15)));
        long id = created.at("/id").asLong();
        requestIds.add(id);
        assertEquals(suggestion.getId().longValue(), created.at("/lines/0/reorderSuggestionId").asLong());
        assertEquals(0, new BigDecimal("2").compareTo(dec(created, "/lines/0/currentStock")));

        postAs("/api/stock-requests/" + id + "/approve", adminToken, "").andExpect(status().isOk());
        JsonNode ordered = data(postAs("/api/stock-requests/" + id + "/create-po", adminToken, "{\"supplierId\":" + supplierId + "}"));
        long poId = ordered.at("/purchaseOrderId").asLong();
        purchaseOrderIds.add(poId);

        ReorderSuggestion closed = reorderSuggestionRepository.findById(suggestion.getId()).orElseThrow();
        assertEquals(ReorderSuggestionStatus.ORDERED, closed.getStatus());
        assertEquals(poId, closed.getPurchaseOrder().getId().longValue());
        // Unit cost defaults to the product's cost price.
        assertEquals(0, new BigDecimal("50").compareTo(dec(data(getAs("/api/purchase-orders/" + poId, adminToken)), "/lines/0/unitCost")));
    }

    @Test
    @Order(60)
    void searchAndSummary() throws Exception {
        String number = data(getAs("/api/stock-requests/" + orderedRequestId, adminToken)).at("/requestNumber").asText();
        mockMvc.perform(get("/api/stock-requests").param("search", number).header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get("/api/stock-requests").param("warehouseId", String.valueOf(warehouseId)).param("status", "REJECTED")
                        .header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2));
        getAs("/api/stock-requests/summary", staffToken).andExpect(status().isOk()).andExpect(jsonPath("$.data.pendingCount").isNumber());
        getAs("/api/stock-requests/999999999", staffToken).andExpect(status().isNotFound());
    }

    // ---------- helpers ----------

    private ReorderSuggestion openSuggestionFor(Long productId) {
        return reorderSuggestionRepository.findByProductIdAndWarehouseIdAndStatus(productId, warehouseId, ReorderSuggestionStatus.OPEN)
                .orElseThrow(() -> new AssertionError("Expected an OPEN reorder suggestion for product " + productId));
    }

    // Records every generated request for cleanup and returns their DTOs.
    private List<JsonNode> trackGenerated(JsonNode result) throws Exception {
        List<JsonNode> generated = new ArrayList<>();
        for (JsonNode number : result.at("/requestNumbers")) {
            JsonNode page = data(getAs("/api/stock-requests?search=" + number.asText(), adminToken));
            JsonNode request = page.at("/content/0");
            requestIds.add(request.at("/id").asLong());
            generated.add(request);
        }
        return generated;
    }

    private Long createProduct(String suffix, int reorderLevel, int costPrice) throws Exception {
        return data(postAs("/api/products", adminToken, "{\"sku\":\"SREQ-" + suffix + "-" + TS + "\",\"name\":\"Sreq product " + suffix
                + "\",\"costPrice\":" + costPrice + ",\"sellingPrice\":" + (costPrice * 2) + ",\"reorderLevel\":" + reorderLevel + "}"))
                .at("/id").asLong();
    }

    private String registerAndLogin(String email, String extraRole) throws Exception {
        String body = "{\"fullName\":\"Sreq E2E\",\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}";
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        if (extraRole != null) {
            User user = userRepository.findByEmail(email).orElseThrow();
            Role role = roleRepository.findByName(extraRole).orElseThrow();
            Set<Role> roles = new HashSet<>();
            roles.add(role);
            user.setRoles(roles);
            userRepository.save(user);
        }
        String loginBody = "{\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}";
        JsonNode login = objectMapper.readTree(mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(loginBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String verifyBody = "{\"challengeToken\":\"" + login.at("/data/challengeToken").asText()
                + "\",\"code\":\"" + login.at("/data/debugCode").asText() + "\"}";
        String verify = mockMvc.perform(post("/api/auth/verify-otp").contentType(MediaType.APPLICATION_JSON).content(verifyBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(verify).at("/data/accessToken").asText();
    }

    private ResultActions postAs(String url, String token, String body) throws Exception {
        return mockMvc.perform(post(url).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions putAs(String url, String token, String body) throws Exception {
        return mockMvc.perform(put(url).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions getAs(String url, String token) throws Exception {
        return mockMvc.perform(get(url).header("Authorization", "Bearer " + token));
    }

    private JsonNode data(ResultActions result) throws Exception {
        String body = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private static BigDecimal dec(JsonNode node, String path) {
        return new BigDecimal(node.at(path).asText());
    }

    private static String requestJson(Long productId, int quantity) {
        return "{\"warehouseId\":" + warehouseId + ",\"notes\":\"E2E\",\"lines\":[{\"productId\":" + productId + ",\"quantity\":" + quantity + "}]}";
    }
}
