package com.company.tai.user;

import com.company.tai.user.entity.Role;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.PermissionRepository;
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
import org.springframework.test.web.servlet.RequestBuilder;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * The project-scope roles (Administrator, Storekeeper, Salesperson, Accountant) plus MANAGER and
 * STAFF, enforced through permissions. Write checks use nonexistent ids, so an allowed role gets
 * past security and fails with 404 while a disallowed one gets 403 — nothing is created.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RolePermissionIntegrationTest {

    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private PermissionRepository permissionRepository;

    private static final long TS = System.currentTimeMillis() / 1000;
    private static final List<String> ROLES = List.of("ADMIN", "MANAGER", "STOREKEEPER", "SALESPERSON", "ACCOUNTANT", "STAFF");
    private static final Map<String, String> tokens = new HashMap<>();
    private static final Map<String, JsonNode> loginData = new HashMap<>();
    private static final String CUSTOM_ROLE = "E2E_ROLE_" + TS;
    private static final String CUSTOM_EMAIL = "perm-e2e-custom-" + TS + "@tai.local";

    private static final String NO_ID = "999999999";

    @AfterAll
    void cleanup() {
        userRepository.findByEmail(CUSTOM_EMAIL).ifPresent(u -> {
            u.setRoles(new HashSet<>(Set.of(roleRepository.findByName("STAFF").orElseThrow())));
            u.setActive(false);
            userRepository.save(u);
        });
        roleRepository.findByName(CUSTOM_ROLE).ifPresent(roleRepository::delete);
        for (String role : ROLES) {
            userRepository.findByEmail(email(role)).ifPresent(u -> { u.setActive(false); userRepository.save(u); });
        }
    }

    @Test
    @Order(1)
    void setup() throws Exception {
        for (String role : ROLES) {
            tokens.put(role, registerAndLogin(email(role), role));
        }
    }

    // ---------- login carries permissions ----------

    @Test
    @Order(5)
    void login_returnsRolesAndPermissions() {
        JsonNode salesperson = loginData.get("SALESPERSON");
        assertEquals("SALESPERSON", salesperson.at("/roles/0").asText());
        Set<String> perms = codes(salesperson.at("/permissions"));
        assertTrue(perms.containsAll(Set.of("SALE_VIEW", "SALE_CREATE", "SALE_REVERSE", "CUSTOMER_MANAGE", "PAYMENT_RECORD")));
        assertFalse(perms.contains("STOCK_ADJUST"));

        assertEquals(Set.of("PRODUCT_VIEW"), codes(loginData.get("STAFF").at("/permissions")));
        // ADMIN holds every permission there is.
        assertEquals(permissionRepository.count(), codes(loginData.get("ADMIN").at("/permissions")).size());
    }

    // ---------- reading ----------

    @Test
    @Order(10)
    void staff_isViewOnly_productsYes_salesCustomersPurchasesNo() throws Exception {
        expectAllowed("STAFF", get("/api/products"));
        expectAllowed("STAFF", get("/api/stock/low-stock"));
        expectDenied("STAFF", get("/api/sales"));
        expectDenied("STAFF", get("/api/customers"));
        expectDenied("STAFF", get("/api/purchase-orders"));
        expectDenied("STAFF", get("/api/stock-requests"));
        expectDenied("STAFF", post("/api/stock/adjustments").contentType(MediaType.APPLICATION_JSON).content(adjustmentJson()));
    }

    @Test
    @Order(11)
    void reads_followTheRoles() throws Exception {
        for (String role : List.of("STOREKEEPER", "SALESPERSON", "ACCOUNTANT", "MANAGER", "ADMIN")) {
            expectAllowed(role, get("/api/sales"));
            expectAllowed(role, get("/api/products"));
        }
        expectAllowed("STOREKEEPER", get("/api/purchase-orders"));
        expectAllowed("ACCOUNTANT", get("/api/purchase-orders"));
        expectDenied("SALESPERSON", get("/api/purchase-orders"));

        expectAllowed("ACCOUNTANT", get("/api/journal-entries"));
        expectAllowed("MANAGER", get("/api/journal-entries"));
        expectDenied("SALESPERSON", get("/api/journal-entries"));
        expectDenied("STOREKEEPER", get("/api/journal-entries"));

        expectAllowed("ACCOUNTANT", get("/api/reports/profit-loss"));
        expectDenied("SALESPERSON", get("/api/reports/profit-loss"));
        expectDenied("STOREKEEPER", get("/api/reports/profit-loss"));

        expectAllowed("ADMIN", get("/api/audit-log"));
        expectDenied("MANAGER", get("/api/audit-log"));
        expectDenied("ACCOUNTANT", get("/api/audit-log"));
    }

    // ---------- the spec's role duties ----------

    @Test
    @Order(20)
    void storekeeper_managesStock_receivesGoods_raisesRequests_processesReturns() throws Exception {
        expectAllowed("STOREKEEPER", post("/api/stock/adjustments").contentType(MediaType.APPLICATION_JSON).content(adjustmentJson()));
        expectAllowed("STOREKEEPER", post("/api/purchase-orders/" + NO_ID + "/receive").contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\":[{\"lineId\":1,\"quantityReceived\":1}]}"));
        expectAllowed("STOREKEEPER", post("/api/stock-requests").contentType(MediaType.APPLICATION_JSON)
                .content("{\"warehouseId\":" + NO_ID + ",\"lines\":[{\"productId\":1,\"quantity\":1}]}"));
        expectAllowed("STOREKEEPER", post("/api/sales/" + NO_ID + "/returns").contentType(MediaType.APPLICATION_JSON).content(returnJson()));

        expectDenied("STOREKEEPER", post("/api/sales").contentType(MediaType.APPLICATION_JSON).content(saleJson()));
        expectDenied("STOREKEEPER", post("/api/stock-requests/" + NO_ID + "/approve").contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    @Test
    @Order(21)
    void salesperson_recordsSales_takesPayments_reversesSales() throws Exception {
        expectAllowed("SALESPERSON", post("/api/sales").contentType(MediaType.APPLICATION_JSON).content(saleJson()));
        expectAllowed("SALESPERSON", get("/api/sales/" + NO_ID + "/invoice"));
        expectAllowed("SALESPERSON", post("/api/sales/" + NO_ID + "/payments").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":1,\"paymentMethod\":\"CASH\"}"));
        expectAllowed("SALESPERSON", post("/api/sales/" + NO_ID + "/reverse").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"wrong customer\",\"refundMethod\":\"CASH\"}"));
        expectAllowed("SALESPERSON", put("/api/customers/" + NO_ID).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"));

        expectDenied("SALESPERSON", post("/api/stock/adjustments").contentType(MediaType.APPLICATION_JSON).content(adjustmentJson()));
        // Denied requests carry valid input: Spring binds and validates arguments before the
        // permission check, so a malformed request would fail with 400 instead of 403.
        expectDenied("SALESPERSON", post("/api/journal-entries/close-period").param("startDate", "2000-01-01").param("endDate", "2000-01-31"));
    }

    @Test
    @Order(22)
    void accountant_postsJournals_recordsPayments_butDoesNotSellOrMoveStock() throws Exception {
        expectAllowed("ACCOUNTANT", put("/api/accounts/" + NO_ID).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"9999\",\"name\":\"x\",\"accountType\":\"EXPENSE\"}"));
        expectAllowed("ACCOUNTANT", post("/api/purchase-orders/" + NO_ID + "/payments").contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1}"));
        expectAllowed("ACCOUNTANT", post("/api/sales/" + NO_ID + "/payments").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":1,\"paymentMethod\":\"CASH\"}"));
        expectAllowed("ACCOUNTANT", get("/api/expenses"));
        expectAllowed("ACCOUNTANT", post("/api/expenses").contentType(MediaType.APPLICATION_JSON).content("{}"));

        expectDenied("ACCOUNTANT", post("/api/sales").contentType(MediaType.APPLICATION_JSON).content(saleJson()));
        expectDenied("ACCOUNTANT", post("/api/stock/adjustments").contentType(MediaType.APPLICATION_JSON).content(adjustmentJson()));
    }

    @Test
    @Order(23)
    void onlyAdmin_approvesStockRequests_andManagesSettings() throws Exception {
        expectAllowed("ADMIN", post("/api/stock-requests/" + NO_ID + "/approve").contentType(MediaType.APPLICATION_JSON).content("{}"));
        expectDenied("MANAGER", post("/api/stock-requests/" + NO_ID + "/approve").contentType(MediaType.APPLICATION_JSON).content("{}"));
        expectDenied("MANAGER", get("/api/roles"));
        expectAllowed("ADMIN", get("/api/roles"));
    }

    // ---------- managing roles and permissions ----------

    @Test
    @Order(30)
    void adminRole_andBuiltInPermissions_areProtected() throws Exception {
        long adminRoleId = roleRepository.findByName("ADMIN").orElseThrow().getId();
        mockMvc.perform(put("/api/roles/" + adminRoleId + "/permissions").header("Authorization", "Bearer " + tokens.get("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"permissionCodes\":[\"PRODUCT_VIEW\"]}"))
                .andExpect(status().isConflict());

        long storekeeperRoleId = roleRepository.findByName("STOREKEEPER").orElseThrow().getId();
        mockMvc.perform(delete("/api/roles/" + storekeeperRoleId).header("Authorization", "Bearer " + tokens.get("ADMIN")))
                .andExpect(status().isConflict());

        long saleCreateId = permissionRepository.findByCode("SALE_CREATE").orElseThrow().getId();
        mockMvc.perform(delete("/api/permissions/" + saleCreateId).header("Authorization", "Bearer " + tokens.get("ADMIN")))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/api/permissions/" + saleCreateId).header("Authorization", "Bearer " + tokens.get("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"SALE_MAKE\",\"description\":\"x\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    @Order(31)
    void editingARolesPermissions_takesEffectImmediately() throws Exception {
        String adminToken = tokens.get("ADMIN");
        JsonNode role = data(mockMvc.perform(post("/api/roles").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + CUSTOM_ROLE + "\",\"description\":\"E2E\"}")));
        long roleId = role.at("/id").asLong();
        mockMvc.perform(put("/api/roles/" + roleId + "/permissions").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"permissionCodes\":[\"SALE_VIEW\"]}"))
                .andExpect(status().isOk());

        String token = registerAndLogin(CUSTOM_EMAIL, CUSTOM_ROLE);
        assertEquals(200, statusFor(token, get("/api/sales")));

        // Revoked while the user is still logged in: the very next request is refused.
        mockMvc.perform(put("/api/roles/" + roleId + "/permissions").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"permissionCodes\":[]}"))
                .andExpect(status().isOk());
        assertEquals(403, statusFor(token, get("/api/sales")));
    }

    // ---------- helpers ----------

    private void expectAllowed(String role, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        int status = statusFor(tokens.get(role), request);
        assertNotEquals(403, status, role + " should be allowed: " + describe(request));
        assertNotEquals(401, status, role + " should be allowed: " + describe(request));
    }

    private void expectDenied(String role, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        assertEquals(403, statusFor(tokens.get(role), request), role + " should be denied: " + describe(request));
    }

    private int statusFor(String token, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
    }

    private static String describe(RequestBuilder request) {
        var built = request.buildRequest(new org.springframework.mock.web.MockServletContext());
        return built.getMethod() + " " + built.getRequestURI();
    }

    private static String email(String role) {
        return "perm-e2e-" + role.toLowerCase() + "-" + TS + "@tai.local";
    }

    private static Set<String> codes(JsonNode array) {
        Set<String> out = new HashSet<>();
        array.forEach(n -> out.add(n.asText()));
        return out;
    }

    private static String adjustmentJson() {
        return "{\"productId\":" + NO_ID + ",\"warehouseId\":" + NO_ID + ",\"adjustmentType\":\"INCREASE\",\"quantity\":1}";
    }

    private static String saleJson() {
        return "{\"customerId\":" + NO_ID + ",\"warehouseId\":" + NO_ID + ",\"paymentType\":\"CASH\",\"lines\":[{\"productId\":" + NO_ID + ",\"quantity\":1}]}";
    }

    private static String returnJson() {
        return "{\"refundMethod\":\"CASH\",\"reason\":\"x\",\"lines\":[{\"saleLineId\":1,\"quantity\":1,\"condition\":\"RESTOCK\"}]}";
    }

    private JsonNode data(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return objectMapper.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
    }

    private String registerAndLogin(String email, String roleName) throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Perm E2E\",\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}"))
                .andExpect(status().isOk());
        User user = userRepository.findByEmail(email).orElseThrow();
        Role role = roleRepository.findByName(roleName).orElseThrow();
        user.setRoles(new HashSet<>(Set.of(role)));
        userRepository.save(user);

        JsonNode login = objectMapper.readTree(mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String verifyBody = "{\"challengeToken\":\"" + login.at("/data/challengeToken").asText()
                + "\",\"code\":\"" + login.at("/data/debugCode").asText() + "\"}";
        JsonNode verified = objectMapper.readTree(mockMvc.perform(post("/api/auth/verify-otp").contentType(MediaType.APPLICATION_JSON)
                        .content(verifyBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
        loginData.put(roleName, verified);
        return verified.at("/accessToken").asText();
    }
}
