package com.company.tai.stockrequest;

import com.company.tai.accounting.entity.JournalSourceType;
import com.company.tai.accounting.repository.JournalEntryRepository;
import com.company.tai.inventory.repository.ProductRepository;
import com.company.tai.inventory.repository.StockAdjustmentRepository;
import com.company.tai.inventory.repository.StockItemRepository;
import com.company.tai.inventory.repository.WarehouseRepository;
import com.company.tai.reorder.repository.ReorderSuggestionRepository;
import com.company.tai.stockrequest.entity.StockRequest;
import com.company.tai.stockrequest.entity.StockRequestSource;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Restocking runs by itself: a stock movement that takes a product to its reorder level raises a
 * stock request and tells the approvers; running out alerts the stock team; approving tells
 * purchasing. Also covers the notification inbox endpoints. Real-time automation is switched off
 * for the rest of the test suite (pom.xml) and back on here.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.reorder.realtime-enabled=true")
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RestockAutomationIntegrationTest {

    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private StockRequestRepository stockRequestRepository;
    @Autowired private ReorderSuggestionRepository reorderSuggestionRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private WarehouseRepository warehouseRepository;
    @Autowired private StockItemRepository stockItemRepository;
    @Autowired private StockAdjustmentRepository stockAdjustmentRepository;
    @Autowired private JournalEntryRepository journalEntryRepository;
    @Autowired private JdbcTemplate jdbc;

    private static final long TS = System.currentTimeMillis() / 1000;
    private static final Instant STARTED = Instant.now();
    private static final String ADMIN = "restock-e2e-admin-" + TS + "@tai.local";
    private static final String MANAGER = "restock-e2e-mgr-" + TS + "@tai.local";
    private static final String KEEPER = "restock-e2e-keeper-" + TS + "@tai.local";
    private static final String SALES = "restock-e2e-sales-" + TS + "@tai.local";
    private static final String PRODUCT_NAME = "Restock product " + TS;

    private static String adminToken;
    private static String managerToken;
    private static String keeperToken;
    private static String salesToken;
    private static Long warehouseId;
    private static Long productId;
    private static Long autoRequestId;

    @AfterAll
    void cleanup() {
        // Every request raised while this ran, including any the automation raised for other
        // warehouses' open suggestions (their suggestions stay open and get picked up again later).
        List<StockRequest> raised = stockRequestRepository.findAll().stream()
                .filter(r -> r.getCreatedAt() != null && !r.getCreatedAt().isBefore(STARTED))
                .filter(r -> r.getSource() == StockRequestSource.AUTO || r.getWarehouse().getId().equals(warehouseId))
                .toList();
        for (StockRequest r : raised) {
            jdbc.update("DELETE FROM notifications WHERE link = ?", "/stock-requests/" + r.getId());
        }
        jdbc.update("DELETE FROM notifications WHERE title LIKE ? OR message LIKE ?", "%" + TS + "%", "%" + TS + "%");
        stockRequestRepository.deleteAll(raised);
        reorderSuggestionRepository.findAll().stream()
                .filter(s -> s.getProduct().getId().equals(productId))
                .forEach(reorderSuggestionRepository::delete);
        var adjustments = stockAdjustmentRepository.findByWarehouseIdOrderByCreatedAtDesc(warehouseId);
        Set<Long> adjustmentIds = new HashSet<>();
        adjustments.forEach(a -> adjustmentIds.add(a.getId()));
        journalEntryRepository.findAll().stream()
                .filter(je -> je.getSourceType() == JournalSourceType.ADJUSTMENT && adjustmentIds.contains(je.getSourceId()))
                .forEach(journalEntryRepository::delete);
        stockAdjustmentRepository.deleteAll(adjustments);
        stockItemRepository.deleteAll(stockItemRepository.findByWarehouseId(warehouseId));
        productRepository.findById(productId).ifPresent(productRepository::delete);
        warehouseRepository.findById(warehouseId).ifPresent(warehouseRepository::delete);
        for (String email : List.of(ADMIN, MANAGER, KEEPER, SALES)) {
            userRepository.findByEmail(email).ifPresent(u -> {
                jdbc.update("DELETE FROM notifications WHERE user_id = ?", u.getId());
                u.setActive(false);
                userRepository.save(u);
            });
        }
    }

    @Test
    @Order(1)
    void setup() throws Exception {
        adminToken = registerAndLogin(ADMIN, "ADMIN");
        managerToken = registerAndLogin(MANAGER, "MANAGER");
        keeperToken = registerAndLogin(KEEPER, "STOREKEEPER");
        salesToken = registerAndLogin(SALES, "SALESPERSON");

        warehouseId = data(postAs("/api/warehouses", adminToken, "{\"name\":\"restock-wh-" + TS + "\"}")).at("/id").asLong();
        productId = data(postAs("/api/products", adminToken, "{\"sku\":\"RESTOCK-" + TS + "\",\"name\":\"" + PRODUCT_NAME
                + "\",\"costPrice\":40,\"sellingPrice\":80,\"reorderLevel\":10}")).at("/id").asLong();
        adjust("INCREASE", 15, "opening stock");
    }

    @Test
    @Order(10)
    void fallingToReorderLevel_raisesRequest_andNotifiesApprovers() throws Exception {
        adjust("DECREASE", 7, "counted short");  // 15 -> 8, at/below the reorder level of 10

        JsonNode note = awaitNotification(adminToken, n -> "STOCK_REQUEST_CREATED".equals(n.at("/type").asText())
                && n.at("/message").asText().contains("RESTOCK-" + TS));
        assertEquals("WARNING", note.at("/severity").asText());
        assertTrue(note.at("/title").asText().contains("needs approval"));
        assertTrue(note.at("/message").asText().contains("8 in stock, reorder level 10"), note.at("/message").asText());
        assertTrue(note.at("/link").asText().startsWith("/stock-requests/"));

        autoRequestId = Long.parseLong(note.at("/link").asText().substring("/stock-requests/".length()));
        JsonNode request = data(getAs("/api/stock-requests/" + autoRequestId, adminToken));
        assertEquals("AUTO", request.at("/source").asText());
        assertEquals("PENDING", request.at("/status").asText());
        assertEquals(warehouseId.longValue(), request.at("/warehouseId").asLong());

        // A salesperson can't approve, so isn't told about it.
        assertFalse(hasNotification(salesToken, n -> n.at("/link").asText().equals("/stock-requests/" + autoRequestId)));
    }

    @Test
    @Order(20)
    void runningOut_alertsStockTeam_andDoesNotRaiseASecondRequest() throws Exception {
        adjust("DAMAGE", 8, "water damage");  // 8 -> 0

        Predicate<JsonNode> outOfStock = n -> "OUT_OF_STOCK".equals(n.at("/type").asText())
                && n.at("/title").asText().contains(PRODUCT_NAME);
        JsonNode note = awaitNotification(keeperToken, outOfStock);
        assertEquals("CRITICAL", note.at("/severity").asText());
        assertTrue(note.at("/message").asText().contains("already pending"), note.at("/message").asText());
        awaitNotification(adminToken, outOfStock);
        assertFalse(hasNotification(salesToken, outOfStock));

        // Still exactly one in-flight request for this product here.
        assertEquals(1, data(getAs("/api/stock-requests?warehouseId=" + warehouseId, adminToken)).at("/totalElements").asLong());
    }

    @Test
    @Order(30)
    void approving_tellsPurchasing() throws Exception {
        postAs("/api/stock-requests/" + autoRequestId + "/approve", adminToken, "{\"note\":\"Order this week\"}")
                .andExpect(status().isOk());

        JsonNode note = awaitNotification(managerToken, n -> "STOCK_REQUEST_APPROVED".equals(n.at("/type").asText())
                && n.at("/link").asText().equals("/stock-requests/" + autoRequestId));
        assertEquals("SUCCESS", note.at("/severity").asText());
        assertTrue(note.at("/title").asText().endsWith("approved — ready to order"));
        assertTrue(note.at("/message").asText().contains("Order this week"));
        // The approver isn't notified about their own action.
        assertFalse(hasNotification(adminToken, n -> "STOCK_REQUEST_APPROVED".equals(n.at("/type").asText())
                && n.at("/link").asText().equals("/stock-requests/" + autoRequestId)));
    }

    @Test
    @Order(40)
    void inbox_summary_markRead_andOwnershipIsEnforced() throws Exception {
        JsonNode summary = data(getAs("/api/notifications/summary", keeperToken));
        assertTrue(summary.at("/unreadCount").asLong() >= 1);
        assertTrue(summary.at("/latestId").asLong() > 0);

        JsonNode first = data(getAs("/api/notifications?unreadOnly=true", keeperToken)).at("/content/0");
        long id = first.at("/id").asLong();

        // Someone else's notification looks like it doesn't exist.
        mockMvc.perform(patch("/api/notifications/" + id + "/read").header("Authorization", "Bearer " + salesToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/notifications/" + id + "/read").header("Authorization", "Bearer " + keeperToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.read").value(true));

        postAs("/api/notifications/read-all", keeperToken, "").andExpect(status().isOk());
        assertEquals(0, data(getAs("/api/notifications/summary", keeperToken)).at("/unreadCount").asLong());
        assertEquals(0, data(getAs("/api/notifications?unreadOnly=true", keeperToken)).at("/totalElements").asLong());

        mockMvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
    }

    @Test
    @Order(50)
    void restocking_closesTheSuggestion() throws Exception {
        adjust("INCREASE", 30, "delivery");  // 0 -> 30, above the reorder level
        long deadline = System.currentTimeMillis() + 10_000;
        boolean stillOpen = true;
        while (stillOpen && System.currentTimeMillis() < deadline) {
            stillOpen = reorderSuggestionRepository.findAll().stream()
                    .anyMatch(s -> s.getProduct().getId().equals(productId)
                            && s.getStatus() == com.company.tai.reorder.entity.ReorderSuggestionStatus.OPEN);
            if (stillOpen) Thread.sleep(200);
        }
        assertFalse(stillOpen, "The open suggestion should close once stock is back above the reorder level");
    }

    // ---------- helpers ----------

    private void adjust(String type, int quantity, String reason) throws Exception {
        postAs("/api/stock/adjustments", adminToken, "{\"productId\":" + productId + ",\"warehouseId\":" + warehouseId
                + ",\"adjustmentType\":\"" + type + "\",\"quantity\":" + quantity + ",\"reason\":\"" + reason + "\"}")
                .andExpect(status().isOk());
    }

    // The automation runs on a background thread after commit, so give it a moment.
    private JsonNode awaitNotification(String token, Predicate<JsonNode> match) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode found = findNotification(token, match);
            if (found != null) return found;
            Thread.sleep(200);
        }
        throw new AssertionError("Expected notification did not arrive within 10s");
    }

    private boolean hasNotification(String token, Predicate<JsonNode> match) throws Exception {
        return findNotification(token, match) != null;
    }

    private JsonNode findNotification(String token, Predicate<JsonNode> match) throws Exception {
        JsonNode page = data(getAs("/api/notifications?size=100", token));
        return StreamSupport.stream(page.at("/content").spliterator(), false).filter(match).findFirst().orElse(null);
    }

    private String registerAndLogin(String email, String roleName) throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Restock E2E\",\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}"))
                .andExpect(status().isOk());
        User user = userRepository.findByEmail(email).orElseThrow();
        Role role = roleRepository.findByName(roleName).orElseThrow();
        user.setRoles(new HashSet<>(Set.of(role)));
        userRepository.save(user);
        JsonNode login = data(postAs("/api/auth/login", null, "{\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}"));
        return data(postAs("/api/auth/verify-otp", null, "{\"challengeToken\":\"" + login.at("/challengeToken").asText()
                + "\",\"code\":\"" + login.at("/debugCode").asText() + "\"}")).at("/accessToken").asText();
    }

    private ResultActions postAs(String url, String token, String body) throws Exception {
        var request = post(url).contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) request.header("Authorization", "Bearer " + token);
        return mockMvc.perform(request);
    }

    private ResultActions getAs(String url, String token) throws Exception {
        return mockMvc.perform(get(url).header("Authorization", "Bearer " + token));
    }

    private JsonNode data(ResultActions result) throws Exception {
        String body = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }
}
