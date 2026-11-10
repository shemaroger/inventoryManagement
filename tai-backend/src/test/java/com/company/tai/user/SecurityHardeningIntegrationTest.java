package com.company.tai.user;

import com.company.tai.accounting.repository.JournalEntryRepository;
import com.company.tai.inventory.entity.StockItem;
import com.company.tai.inventory.repository.StockItemRepository;
import com.company.tai.sales.entity.Customer;
import com.company.tai.sales.repository.CustomerRepository;
import com.company.tai.sales.repository.SaleRepository;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Login-code abuse limits, immediate lock-out of deactivated users, and the concurrency
 * safeguards (row locks, optimistic version on Customer, non-negative stock constraint).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SecurityHardeningIntegrationTest {

    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private SaleRepository saleRepository;
    @Autowired private StockItemRepository stockItemRepository;
    @Autowired private JournalEntryRepository journalEntryRepository;

    private static final long TS = System.currentTimeMillis() / 1000;
    private static final String ADMIN = "harden-e2e-admin-" + TS + "@tai.local";
    private static final String USER_A = "harden-e2e-a-" + TS + "@tai.local";
    private static final String USER_B = "harden-e2e-b-" + TS + "@tai.local";
    private static final String USER_C = "harden-e2e-c-" + TS + "@tai.local";

    private static String adminToken;
    private static Long customerId;
    private static Long saleId;

    @AfterAll
    void cleanup() {
        if (saleId != null) {
            journalEntryRepository.findAll().stream()
                    .filter(je -> ("Sale #" + saleId).equals(je.getReference()))
                    .forEach(journalEntryRepository::delete);
            saleRepository.findById(saleId).ifPresent(saleRepository::delete);
        }
        if (customerId != null) customerRepository.findById(customerId).ifPresent(customerRepository::delete);
        for (String email : List.of(ADMIN, USER_A, USER_B, USER_C)) {
            userRepository.findByEmail(email).ifPresent(u -> { u.setActive(false); userRepository.save(u); });
        }
    }

    @Test
    @Order(1)
    void setup() throws Exception {
        for (String email : List.of(ADMIN, USER_A, USER_B, USER_C)) register(email);
        User admin = userRepository.findByEmail(ADMIN).orElseThrow();
        admin.setRoles(new HashSet<>(Set.of(roleRepository.findByName("ADMIN").orElseThrow())));
        userRepository.save(admin);
        adminToken = loginAndVerify(ADMIN);
    }

    // ---------- login codes ----------

    @Test
    @Order(10)
    void newCode_invalidatesEarlierOnes() throws Exception {
        JsonNode first = login(USER_A);
        JsonNode second = login(USER_A);
        verify(first).andExpect(status().isConflict());   // superseded by the second code
        verify(second).andExpect(status().isOk());
    }

    @Test
    @Order(11)
    void resend_immediately_isRateLimited() throws Exception {
        JsonNode challenge = login(USER_A);
        mockMvc.perform(post("/api/auth/resend-otp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challengeToken\":\"" + challenge.at("/challengeToken").asText() + "\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("wait")));
    }

    @Test
    @Order(12)
    void sixthCodeWithinWindow_isRefused() throws Exception {
        for (int i = 0; i < 5; i++) login(USER_B);
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + USER_B + "\",\"password\":\"Passw0rd1\"}"))
                .andExpect(status().isTooManyRequests());
    }

    // ---------- deactivation ----------

    @Test
    @Order(20)
    void deactivatedUser_losesAccessOnTheNextRequest() throws Exception {
        String token = loginAndVerify(USER_C);
        mockMvc.perform(get("/api/products").header("Authorization", "Bearer " + token)).andExpect(status().isOk());

        long userId = userRepository.findByEmail(USER_C).orElseThrow().getId();
        mockMvc.perform(patch("/api/users/" + userId + "/deactivate").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/products").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
    }

    // ---------- concurrency ----------

    @Test
    @Order(30)
    void twoSimultaneousCompletes_onlyOneMovesStock() throws Exception {
        StockItem item = stockItemRepository.findAll().stream()
                .filter(si -> si.getQuantity().compareTo(BigDecimal.valueOf(50)) > 0)
                .findFirst().orElseThrow(() -> new IllegalStateException("No stock item with enough quantity to test against"));
        Long productId = item.getProduct().getId();
        Long warehouseId = item.getWarehouse().getId();

        customerId = data(mockMvc.perform(post("/api/customers").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"harden-cust-" + TS + "\",\"creditLimit\":0,\"customerCategory\":\"RETAIL\"}"))).at("/id").asLong();
        saleId = data(mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerId\":" + customerId + ",\"warehouseId\":" + warehouseId + ",\"paymentType\":\"CASH\","
                        + "\"lines\":[{\"productId\":" + productId + ",\"quantity\":3}]}"))).at("/id").asLong();
        mockMvc.perform(patch("/api/sales/" + saleId + "/confirm").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        BigDecimal before = stockItemRepository.findByProductIdAndWarehouseId(productId, warehouseId).orElseThrow().getQuantity();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(pool.submit(() -> {
                go.await();
                return mockMvc.perform(patch("/api/sales/" + saleId + "/complete").header("Authorization", "Bearer " + adminToken))
                        .andReturn().getResponse().getStatus();
            }));
        }
        go.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : results) statuses.add(f.get());
        pool.shutdown();

        assertEquals(1, statuses.stream().filter(s -> s == 200).count(), "Exactly one completion succeeds: " + statuses);
        assertEquals(1, statuses.stream().filter(s -> s == 409).count(), "The other is refused: " + statuses);
        BigDecimal after = stockItemRepository.findByProductIdAndWarehouseId(productId, warehouseId).orElseThrow().getQuantity();
        assertEquals(0, before.subtract(BigDecimal.valueOf(3)).compareTo(after), "Stock moves once, not twice");
    }

    @Test
    @Order(31)
    void staleCustomerWrite_isRejected() {
        Customer first = customerRepository.findById(customerId).orElseThrow();
        Customer stale = customerRepository.findById(customerId).orElseThrow();
        first.setCurrentBalance(first.getCurrentBalance().add(BigDecimal.ONE));
        customerRepository.save(first);
        stale.setCurrentBalance(stale.getCurrentBalance().add(BigDecimal.TEN));
        assertThrows(ObjectOptimisticLockingFailureException.class, () -> customerRepository.save(stale));
    }

    @Test
    @Order(32)
    void database_refusesNegativeStock() {
        StockItem item = stockItemRepository.findAll().stream().findFirst().orElseThrow();
        item.setQuantity(BigDecimal.valueOf(-1));
        assertThrows(DataIntegrityViolationException.class, () -> stockItemRepository.saveAndFlush(item));
    }

    // ---------- helpers ----------

    private void register(String email) throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Harden E2E\",\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").doesNotExist());
    }

    private JsonNode login(String email) throws Exception {
        return data(mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}")));
    }

    private org.springframework.test.web.servlet.ResultActions verify(JsonNode challenge) throws Exception {
        return mockMvc.perform(post("/api/auth/verify-otp").contentType(MediaType.APPLICATION_JSON)
                .content("{\"challengeToken\":\"" + challenge.at("/challengeToken").asText()
                        + "\",\"code\":\"" + challenge.at("/debugCode").asText() + "\"}"));
    }

    private String loginAndVerify(String email) throws Exception {
        return data(verify(login(email))).at("/accessToken").asText();
    }

    private JsonNode data(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return objectMapper.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
    }
}
