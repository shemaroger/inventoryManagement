package com.company.tai.sales;

import com.company.tai.inventory.repository.ProductRepository;
import com.company.tai.inventory.repository.StockItemRepository;
import com.company.tai.inventory.repository.WarehouseRepository;
import com.company.tai.sales.repository.CustomerRepository;
import com.company.tai.sales.repository.SalePaymentRepository;
import com.company.tai.sales.repository.SaleRepository;
import com.company.tai.user.entity.Role;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.RoleRepository;
import com.company.tai.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for the Sales domain (CustomerController, SaleController,
 * SalePaymentController), run against the real dev Postgres database on a random port so it
 * does not collide with the already-running dev server on :8080.
 *
 * <p>Uses an existing product/warehouse pair with ample stock (looked up at runtime rather than
 * hardcoded, so this doesn't break if seed data ids differ), and drives the full
 * QUOTATION -> CONFIRMED -> COMPLETED lifecycle plus payments through the real HTTP endpoints.
 * All rows created here are removed in {@link #cleanup()}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SalesDomainIntegrationTest {

    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private SaleRepository saleRepository;
    @Autowired private SalePaymentRepository salePaymentRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private WarehouseRepository warehouseRepository;
    @Autowired private StockItemRepository stockItemRepository;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private static final long TS = System.currentTimeMillis() / 1000;
    private static final String ADMIN_EMAIL = "sales-e2e-admin-" + TS + "@tai.local";
    private static final String STAFF_EMAIL = "sales-e2e-staff-" + TS + "@tai.local";
    private static final String MANAGER_EMAIL = "sales-e2e-mgr-" + TS + "@tai.local";

    private static String adminToken;
    private static String staffToken;
    private static String managerToken;

    private static Long productId;
    private static Long warehouseId;

    private static Long customerId;
    private static Long saleId;          // CASH quotation -> completed
    private static Long creditSaleId;    // CREDIT sale used for payments
    private static Long cleanupSaleId2;  // insufficient-stock sale, cancelled
    private static Long partialSaleId;   // CREDIT sale with a partial payment, edited before completion
    private static final java.util.List<Long> extraSaleIds = new java.util.ArrayList<>(); // cash sales by payment method
    private static String cashInvoiceNumber;
    private static final java.util.List<Long> receivingAccountIds = new java.util.ArrayList<>();

    @AfterAll
    void cleanup() {
        if (creditSaleId != null) salePaymentRepository.findBySaleIdOrderByPaymentDateDesc(creditSaleId)
                .forEach(salePaymentRepository::delete);
        if (saleId != null) saleRepository.findById(saleId).ifPresent(saleRepository::delete);
        if (creditSaleId != null) saleRepository.findById(creditSaleId).ifPresent(saleRepository::delete);
        if (cleanupSaleId2 != null) saleRepository.findById(cleanupSaleId2).ifPresent(saleRepository::delete);
        if (partialSaleId != null) {
            salePaymentRepository.findBySaleIdOrderByPaymentDateDesc(partialSaleId).forEach(salePaymentRepository::delete);
            saleRepository.findById(partialSaleId).ifPresent(saleRepository::delete);
        }
        extraSaleIds.forEach(id -> {
            salePaymentRepository.findBySaleIdOrderByPaymentDateDesc(id).forEach(salePaymentRepository::delete);
            saleRepository.findById(id).ifPresent(saleRepository::delete);
        });
        receivingAccountIds.forEach(id -> jdbc.update("DELETE FROM payment_accounts WHERE id = ?", id));
        if (customerId != null) customerRepository.findById(customerId).ifPresent(customerRepository::delete);
        // The admin account is left in place: completing sales above posted stock_adjustments
        // rows (performed_by = this user) via StockService, and those rows are inventory-domain
        // data this test must not delete — deleting the user would violate that FK. The account
        // is a harmless timestamped throwaway (sales-e2e-admin-<ts>@tai.local).
        userRepository.findByEmail(STAFF_EMAIL).ifPresent(userRepository::delete);
        userRepository.findByEmail(MANAGER_EMAIL).ifPresent(userRepository::delete);
    }

    // ---------- setup helpers ----------

    @Test
    @org.junit.jupiter.api.Order(1)
    void setup_registerUsersAndPickFixtures() throws Exception {
        adminToken = registerAndLogin(ADMIN_EMAIL, "ADMIN");
        staffToken = registerAndLogin(STAFF_EMAIL, null);
        managerToken = registerAndLogin(MANAGER_EMAIL, "MANAGER");

        // Pick a product/warehouse pair with plenty of stock so quantity-based tests are stable.
        var stockItem = stockItemRepository.findAll().stream()
                .filter(si -> si.getQuantity().compareTo(BigDecimal.valueOf(50)) > 0)
                .findFirst().orElseThrow(() -> new IllegalStateException("No stock item with enough quantity to test against"));
        productId = stockItem.getProduct().getId();
        warehouseId = stockItem.getWarehouse().getId();
    }

    private String registerAndLogin(String email, String extraRole) throws Exception {
        String body = "{\"fullName\":\"Sales E2E\",\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}";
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
        String response = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(loginBody))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var node = objectMapper.readTree(response);
        String challengeToken = node.at("/data/challengeToken").asText();
        String code = node.at("/data/debugCode").asText();

        String verifyBody = "{\"challengeToken\":\"" + challengeToken + "\",\"code\":\"" + code + "\"}";
        String verifyResponse = mockMvc.perform(post("/api/auth/verify-otp").contentType(MediaType.APPLICATION_JSON).content(verifyBody))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(verifyResponse).at("/data/accessToken").asText();
    }

    // ---------- Customers ----------

    @Test
    @org.junit.jupiter.api.Order(10)
    void customers_create_missingName_badRequest() throws Exception {
        mockMvc.perform(post("/api/customers").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"creditLimit\":1000}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @org.junit.jupiter.api.Order(11)
    void customers_create_negativeCreditLimit_badRequest() throws Exception {
        mockMvc.perform(post("/api/customers").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"neg-" + TS + "\",\"creditLimit\":-1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @org.junit.jupiter.api.Order(12)
    void customers_create_noAuth_unauthorized() throws Exception {
        mockMvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"noauth-" + TS + "\",\"creditLimit\":1000}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @org.junit.jupiter.api.Order(13)
    void customers_create_staffForbidden() throws Exception {
        mockMvc.perform(post("/api/customers").header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"staff-" + TS + "\",\"creditLimit\":1000}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @org.junit.jupiter.api.Order(14)
    void customers_create_success() throws Exception {
        String body = "{\"name\":\"cust-e2e-" + TS + "\",\"creditLimit\":50000,\"customerCategory\":\"RETAIL\"}";
        String response = mockMvc.perform(post("/api/customers").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentBalance").value(0))
                .andReturn().getResponse().getContentAsString();
        customerId = objectMapper.readTree(response).at("/data/id").asLong();
    }

    @Test
    @org.junit.jupiter.api.Order(15)
    void customers_update_nonexistent_notFound() throws Exception {
        mockMvc.perform(put("/api/customers/999999999").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\",\"creditLimit\":1}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @org.junit.jupiter.api.Order(16)
    void customers_statement_nonexistent_notFound() throws Exception {
        mockMvc.perform(get("/api/customers/999999999/statement").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNotFound());
    }

    @Test
    @org.junit.jupiter.api.Order(17)
    void customers_statement_freshCustomer_isEmpty() throws Exception {
        mockMvc.perform(get("/api/customers/" + customerId + "/statement").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    // ---------- Sales: validation & FK checks ----------

    @Test
    @org.junit.jupiter.api.Order(20)
    void sales_create_invalidCustomer_notFound() throws Exception {
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(999999999L, warehouseId, "CASH", productId, 1)))
                .andExpect(status().isNotFound());
    }

    @Test
    @org.junit.jupiter.api.Order(21)
    void sales_create_invalidWarehouse_notFound() throws Exception {
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(customerId, 999999999L, "CASH", productId, 1)))
                .andExpect(status().isNotFound());
    }

    @Test
    @org.junit.jupiter.api.Order(22)
    void sales_create_invalidProduct_notFound() throws Exception {
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(customerId, warehouseId, "CASH", 999999999L, 1)))
                .andExpect(status().isNotFound());
    }

    @Test
    @org.junit.jupiter.api.Order(23)
    void sales_create_zeroQuantity_badRequest() throws Exception {
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(customerId, warehouseId, "CASH", productId, 0)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @org.junit.jupiter.api.Order(24)
    void sales_create_emptyLines_badRequest() throws Exception {
        String body = "{\"customerId\":" + customerId + ",\"warehouseId\":" + warehouseId
                + ",\"paymentType\":\"CASH\",\"lines\":[]}";
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    @org.junit.jupiter.api.Order(25)
    void sales_create_staffForbidden() throws Exception {
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(customerId, warehouseId, "CASH", productId, 1)))
                .andExpect(status().isForbidden());
    }

    @Test
    @org.junit.jupiter.api.Order(26)
    void sales_create_noAuth_unauthorized() throws Exception {
        mockMvc.perform(post("/api/sales")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(customerId, warehouseId, "CASH", productId, 1)))
                .andExpect(status().isUnauthorized());
    }

    // ---------- Sales: full CASH lifecycle ----------

    @Test
    @org.junit.jupiter.api.Order(30)
    void sales_create_success_isQuotation() throws Exception {
        String response = mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(customerId, warehouseId, "CASH", productId, 2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("QUOTATION"))
                .andReturn().getResponse().getContentAsString();
        saleId = objectMapper.readTree(response).at("/data/id").asLong();
    }

    @Test
    @org.junit.jupiter.api.Order(31)
    void sales_complete_beforeConfirm_conflict() throws Exception {
        mockMvc.perform(patch("/api/sales/" + saleId + "/complete").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    @Test
    @org.junit.jupiter.api.Order(32)
    void sales_confirm_success() throws Exception {
        mockMvc.perform(patch("/api/sales/" + saleId + "/confirm").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sale.status").value("CONFIRMED"));
    }

    @Test
    @org.junit.jupiter.api.Order(33)
    void sales_confirm_alreadyConfirmed_conflict() throws Exception {
        mockMvc.perform(patch("/api/sales/" + saleId + "/confirm").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    @Test
    @org.junit.jupiter.api.Order(34)
    void sales_complete_success_decrementsStock() throws Exception {
        BigDecimal before = stockItemRepository.findByProductIdAndWarehouseId(productId, warehouseId)
                .orElseThrow().getQuantity();

        mockMvc.perform(patch("/api/sales/" + saleId + "/complete").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        BigDecimal after = stockItemRepository.findByProductIdAndWarehouseId(productId, warehouseId)
                .orElseThrow().getQuantity();
        assertEquals(0, before.subtract(BigDecimal.valueOf(2)).compareTo(after),
                "Completing a sale must decrement warehouse stock by the sold quantity");
    }

    @Test
    @org.junit.jupiter.api.Order(38)
    void sales_quotation_hasNoInvoice() throws Exception {
        String response = mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(customerId, warehouseId, "CASH", productId, 1)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode data = objectMapper.readTree(response).at("/data");
        assertTrue(data.at("/invoiceNumber").isNull() || data.at("/invoiceNumber").isMissingNode(),
                "A quotation must not have an invoice number");
        long quotationId = data.at("/id").asLong();

        // A quotation prints as a quotation: no invoice number, nothing paid, the whole total due.
        mockMvc.perform(get("/api/sales/" + quotationId + "/invoice").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.invoiceNumber").doesNotExist())
                .andExpect(jsonPath("$.data.amountPaid").value(0));

        saleRepository.deleteById(quotationId);
    }

    @Test
    @org.junit.jupiter.api.Order(35)
    void sales_completed_hasInvoice_paidInFullForCash() throws Exception {
        String saleResponse = mockMvc.perform(get("/api/sales/" + saleId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.invoiceNumber").value(org.hamcrest.Matchers.matchesPattern("INV-\\d{6}")))
                .andExpect(jsonPath("$.data.invoiceDate").value(java.time.LocalDate.now().toString()))
                .andReturn().getResponse().getContentAsString();
        JsonNode sale = objectMapper.readTree(saleResponse).at("/data");
        cashInvoiceNumber = sale.at("/invoiceNumber").asText();
        BigDecimal total = new BigDecimal(sale.at("/totalAmount").asText());

        // STAFF (what self-registration hands out) must not see sales or invoices at all.
        mockMvc.perform(get("/api/sales/" + saleId + "/invoice").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/sales").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());

        String invoiceResponse = mockMvc.perform(get("/api/sales/" + saleId + "/invoice").header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.invoiceNumber").value(cashInvoiceNumber))
                .andExpect(jsonPath("$.data.sale.id").value(saleId))
                .andExpect(jsonPath("$.data.customer.name").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        JsonNode invoice = objectMapper.readTree(invoiceResponse).at("/data");
        assertEquals(0, total.compareTo(new BigDecimal(invoice.at("/amountPaid").asText())),
                "A CASH sale is paid in full at completion");
        assertEquals(0, BigDecimal.ZERO.compareTo(new BigDecimal(invoice.at("/balanceDue").asText())));

        mockMvc.perform(get("/api/sales").param("search", cashInvoiceNumber).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(saleId));
    }

    @Test
    @org.junit.jupiter.api.Order(36)
    void sales_complete_alreadyCompleted_conflict() throws Exception {
        mockMvc.perform(patch("/api/sales/" + saleId + "/complete").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    @Test
    @org.junit.jupiter.api.Order(37)
    void sales_cancel_completedSale_conflict() throws Exception {
        mockMvc.perform(patch("/api/sales/" + saleId + "/cancel").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    // ---------- Sales: insufficient stock ----------

    @Test
    @org.junit.jupiter.api.Order(40)
    void sales_complete_insufficientStock_rejectedAndStockUnchanged() throws Exception {
        BigDecimal available = stockItemRepository.findByProductIdAndWarehouseId(productId, warehouseId)
                .orElseThrow().getQuantity();
        BigDecimal tooMany = available.add(BigDecimal.valueOf(1_000_000));

        String response = mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(customerId, warehouseId, "CASH", productId, tooMany.intValue())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        cleanupSaleId2 = objectMapper.readTree(response).at("/data/id").asLong();

        mockMvc.perform(patch("/api/sales/" + cleanupSaleId2 + "/confirm").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stockWarnings").isNotEmpty());

        mockMvc.perform(patch("/api/sales/" + cleanupSaleId2 + "/complete").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        BigDecimal unchanged = stockItemRepository.findByProductIdAndWarehouseId(productId, warehouseId)
                .orElseThrow().getQuantity();
        assertEquals(0, available.compareTo(unchanged), "A rejected completion must not move any stock");

        mockMvc.perform(patch("/api/sales/" + cleanupSaleId2 + "/cancel").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        assertTrue(saleRepository.findById(cleanupSaleId2).orElseThrow().getInvoiceNumber() == null,
                "A rejected completion must not leave an invoice number on the sale");
        mockMvc.perform(get("/api/sales/" + cleanupSaleId2 + "/invoice").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());
    }

    // ---------- Credit limit enforcement ----------

    @Test
    @org.junit.jupiter.api.Order(50)
    void sales_creditSale_exceedingLimit_rejectedThenAdminOverrideSucceeds() throws Exception {
        // Customer's credit limit is 50000; derive a quantity whose VAT-inclusive total exceeds
        // it from the actual product price, rather than a hardcoded quantity — the specific
        // product/price picked in setUp() varies with whatever stock happens to be seeded.
        var sellingPrice = productRepository.findById(productId).orElseThrow().getSellingPrice();
        int exceedingQty = sellingPrice.compareTo(BigDecimal.ZERO) > 0
                ? BigDecimal.valueOf(60000).divide(sellingPrice, 0, java.math.RoundingMode.UP).intValue() + 1
                : 60;

        String response = mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saleJson(customerId, warehouseId, "CREDIT", productId, exceedingQty)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        creditSaleId = objectMapper.readTree(response).at("/data/id").asLong();
        mockMvc.perform(patch("/api/sales/" + creditSaleId + "/confirm").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Without override: rejected for exceeding credit limit.
        mockMvc.perform(patch("/api/sales/" + creditSaleId + "/complete").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Manager cannot override.
        mockMvc.perform(patch("/api/sales/" + creditSaleId + "/complete?override=true").header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isConflict());

        // Admin can override.
        mockMvc.perform(patch("/api/sales/" + creditSaleId + "/complete?override=true").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    @Test
    @org.junit.jupiter.api.Order(51)
    void sales_creditInvoice_isNextInSeries_withFullBalanceDue() throws Exception {
        String response = mockMvc.perform(get("/api/sales/" + creditSaleId + "/invoice").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode invoice = objectMapper.readTree(response).at("/data");

        // The insufficient-stock completion (Order 40) failed in between: the series must still be
        // gapless. Assumes nothing else completes a sale against the dev DB while this class runs.
        long cashNumber = Long.parseLong(cashInvoiceNumber.substring(4));
        long creditNumber = Long.parseLong(invoice.at("/invoiceNumber").asText().substring(4));
        assertEquals(cashNumber + 1, creditNumber, "Invoice numbers must be sequential with no gaps");

        BigDecimal total = new BigDecimal(invoice.at("/sale/totalAmount").asText());
        assertEquals(0, BigDecimal.ZERO.compareTo(new BigDecimal(invoice.at("/amountPaid").asText())));
        assertEquals(0, total.compareTo(new BigDecimal(invoice.at("/balanceDue").asText())));
    }

    // ---------- Payments ----------

    @Test
    @org.junit.jupiter.api.Order(60)
    void payments_onNonCompletedSale_rejected() throws Exception {
        // sales_complete_insufficientStock_rejectedAndStockUnchanged cancelled cleanupSaleId2, a
        // non-COMPLETED sale — recording a payment against it must be refused.
        mockMvc.perform(post("/api/sales/" + cleanupSaleId2 + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100,\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    @org.junit.jupiter.api.Order(61)
    void payments_invalidSale_notFound() throws Exception {
        mockMvc.perform(post("/api/sales/999999999/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100,\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @org.junit.jupiter.api.Order(62)
    void payments_zeroOrNegativeAmount_badRequest() throws Exception {
        mockMvc.perform(post("/api/sales/" + creditSaleId + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":0,\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/sales/" + creditSaleId + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":-5,\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @org.junit.jupiter.api.Order(63)
    void payments_staffForbidden() throws Exception {
        mockMvc.perform(post("/api/sales/" + creditSaleId + "/payments").header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100,\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @org.junit.jupiter.api.Order(64)
    void payments_overpayment_rejected() throws Exception {
        // The credit sale's total is well over 50000 (its own credit limit) but nowhere near
        // this absurd figure, so this must always exceed the remaining balance owed.
        mockMvc.perform(post("/api/sales/" + creditSaleId + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":999999999,\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    @org.junit.jupiter.api.Order(65)
    void payments_partialThenFull_succeedsAndReducesBalance() throws Exception {
        String saleResponse = mockMvc.perform(get("/api/sales/" + creditSaleId).header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getContentAsString();
        BigDecimal total = new BigDecimal(objectMapper.readTree(saleResponse).at("/data/totalAmount").asText());
        BigDecimal partial = total.divide(BigDecimal.valueOf(2));

        mockMvc.perform(post("/api/sales/" + creditSaleId + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + partial + ",\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isOk());

        // Overpaying the now-smaller remaining balance must still be rejected.
        mockMvc.perform(post("/api/sales/" + creditSaleId + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + total + ",\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isConflict());

        BigDecimal remaining = total.subtract(partial);
        mockMvc.perform(post("/api/sales/" + creditSaleId + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":" + remaining + ",\"paymentMethod\":\"BANK_TRANSFER\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/sales/" + creditSaleId + "/payments").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/customers/" + customerId + "/statement").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[-1].runningBalance").value(0.0));
    }

    @Test
    @org.junit.jupiter.api.Order(66)
    void invoice_afterFullPayment_hasNoBalanceDue() throws Exception {
        String response = mockMvc.perform(get("/api/sales/" + creditSaleId + "/invoice").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode invoice = objectMapper.readTree(response).at("/data");
        assertEquals(0, new BigDecimal(invoice.at("/sale/totalAmount").asText())
                .compareTo(new BigDecimal(invoice.at("/amountPaid").asText())));
        assertEquals(0, BigDecimal.ZERO.compareTo(new BigDecimal(invoice.at("/balanceDue").asText())));
    }

    @Test
    @org.junit.jupiter.api.Order(67)
    void invoice_nonexistentSale_notFound_andNoAuth_unauthorized() throws Exception {
        mockMvc.perform(get("/api/sales/999999999/invoice").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/sales/" + saleId + "/invoice"))
                .andExpect(status().isUnauthorized());
    }

    // ---------- Editing quotations and partial payment ----------

    // 1 x 1000 + 18% VAT = 1180; 500 paid now leaves 680 on account.
    private static String partialJson(Number qty, String deposit, String paymentType) {
        return "{\"customerId\":" + customerId + ",\"warehouseId\":" + warehouseId + ",\"paymentType\":\"" + paymentType + "\""
                + (deposit != null ? ",\"depositAmount\":" + deposit + ",\"depositMethod\":\"MOBILE_MONEY\"" : "")
                + ",\"lines\":[{\"productId\":" + productId + ",\"quantity\":" + qty + ",\"unitPrice\":1000}]}";
    }

    @Test
    @org.junit.jupiter.api.Order(70)
    void partialPayment_rules() throws Exception {
        // Only on credit terms, and less than the total.
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(partialJson(1, "500", "CASH")))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(partialJson(1, "1180", "CREDIT")))
                .andExpect(status().isConflict());
    }

    @Test
    @org.junit.jupiter.api.Order(71)
    void quotation_canBeEdited_thenCompletedWithPartialPayment() throws Exception {
        String created = mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(partialJson(2, null, "CASH")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        partialSaleId = objectMapper.readTree(created).at("/data/id").asLong();

        // Edit: one unit instead of two, switched to credit with 500 paid now.
        mockMvc.perform(put("/api/sales/" + partialSaleId).header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(partialJson(1, "500", "CREDIT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("QUOTATION"))
                .andExpect(jsonPath("$.data.lines.length()").value(1))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(1))
                .andExpect(jsonPath("$.data.totalAmount").value(1180.0))
                .andExpect(jsonPath("$.data.depositAmount").value(500.0))
                .andExpect(jsonPath("$.data.depositMethod").value("MOBILE_MONEY"));

        BigDecimal balanceBefore = customerRepository.findById(customerId).orElseThrow().getCurrentBalance();
        mockMvc.perform(patch("/api/sales/" + partialSaleId + "/confirm").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/sales/" + partialSaleId + "/complete").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // The 500 is recorded as a payment; only 680 goes on the customer's account.
        mockMvc.perform(get("/api/sales/" + partialSaleId + "/payments").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].amount").value(500.0))
                .andExpect(jsonPath("$.data[0].paymentMethod").value("MOBILE_MONEY"));
        BigDecimal balanceAfter = customerRepository.findById(customerId).orElseThrow().getCurrentBalance();
        assertEquals(0, new BigDecimal("680").compareTo(balanceAfter.subtract(balanceBefore)));
        mockMvc.perform(get("/api/sales/" + partialSaleId + "/invoice").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.amountPaid").value(500.0))
                .andExpect(jsonPath("$.data.balanceDue").value(680.0));

        // Once completed it can no longer be edited.
        mockMvc.perform(put("/api/sales/" + partialSaleId).header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(partialJson(1, null, "CASH")))
                .andExpect(status().isConflict());
    }

    @Test
    @org.junit.jupiter.api.Order(72)
    void edit_requiresSaleCreate() throws Exception {
        mockMvc.perform(put("/api/sales/" + partialSaleId).header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON).content(partialJson(1, null, "CASH")))
                .andExpect(status().isForbidden());
    }

    // A cash sale paid by mobile money is booked to Bank (1010); one paid in cash to Cash (1000).
    @Test
    @org.junit.jupiter.api.Order(73)
    void cashSale_paidByMobileMoney_isBookedToBank() throws Exception {
        String body = "{\"customerId\":" + customerId + ",\"warehouseId\":" + warehouseId + ",\"paymentType\":\"CASH\""
                + ",\"depositMethod\":\"MOBILE_MONEY\",\"lines\":[{\"productId\":" + productId + ",\"quantity\":1,\"unitPrice\":1000}]}";
        long momoSale = completeSale(body);
        assertEquals("MOBILE_MONEY", saleRepository.findById(momoSale).orElseThrow().getDepositMethod().name());
        assertEquals(0, new BigDecimal("1180").compareTo(debitTo(momoSale, "1010")));
        assertEquals(0, BigDecimal.ZERO.compareTo(debitTo(momoSale, "1000")));

        // No method given: a cash sale is cash.
        long cashSale = completeSale(partialJson(1, null, "CASH"));
        assertEquals(0, new BigDecimal("1180").compareTo(debitTo(cashSale, "1000")));
        assertEquals(0, BigDecimal.ZERO.compareTo(debitTo(cashSale, "1010")));
    }

    // Once the company lists its mobile money numbers and bank accounts, money received that way
    // must say which one received it — on the sale and on later payments.
    @Test
    @org.junit.jupiter.api.Order(74)
    void receivingAccount_isChosenForMobileMoneyAndBank() throws Exception {
        long momo = addReceivingAccount("MOBILE_MONEY", "MTN MoMo", "0788" + (TS % 1000000));
        long bank = addReceivingAccount("BANK_TRANSFER", "Bank of Kigali", "BK-" + TS);

        // Same number twice is refused.
        mockMvc.perform(post("/api/payment-accounts").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"MOBILE_MONEY\",\"provider\":\"MTN\",\"accountNumber\":\"0788" + (TS % 1000000) + "\"}"))
                .andExpect(status().isConflict());
        // Only administrators manage the list.
        mockMvc.perform(post("/api/payment-accounts").header("Authorization", "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"MOBILE_MONEY\",\"provider\":\"MTN\",\"accountNumber\":\"0700000000\"}"))
                .andExpect(status().isForbidden());
        // Anyone signed in can read it, to pick from it.
        mockMvc.perform(get("/api/payment-accounts").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isOk());

        String momoSale = "{\"customerId\":" + customerId + ",\"warehouseId\":" + warehouseId + ",\"paymentType\":\"CASH\""
                + ",\"depositMethod\":\"MOBILE_MONEY\"%s,\"lines\":[{\"productId\":" + productId + ",\"quantity\":1,\"unitPrice\":1000}]}";
        // Missing, of the wrong kind, or on a cash payment: refused.
        for (String account : new String[]{"", ",\"depositAccountId\":" + bank}) {
            mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON).content(momoSale.formatted(account)))
                    .andExpect(status().isConflict());
        }
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(momoSale.formatted(",\"depositAccountId\":" + momo).replace("\"MOBILE_MONEY\"", "\"CASH\"")))
                .andExpect(status().isConflict());

        long sale = completeSale(momoSale.formatted(",\"depositAccountId\":" + momo));
        mockMvc.perform(get("/api/sales/" + sale).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.depositAccountId").value(momo))
                .andExpect(jsonPath("$.data.depositAccountLabel").value("MTN MoMo · 0788" + (TS % 1000000)));

        // A partial payment and a later payment each keep their account.
        long credit = completeSale("{\"customerId\":" + customerId + ",\"warehouseId\":" + warehouseId
                + ",\"paymentType\":\"CREDIT\",\"depositAmount\":500,\"depositMethod\":\"MOBILE_MONEY\",\"depositAccountId\":" + momo
                + ",\"lines\":[{\"productId\":" + productId + ",\"quantity\":1,\"unitPrice\":1000}]}");
        mockMvc.perform(post("/api/sales/" + credit + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100,\"paymentMethod\":\"BANK_TRANSFER\",\"accountId\":" + bank + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountLabel").value("Bank of Kigali · BK-" + TS));
        mockMvc.perform(post("/api/sales/" + credit + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":100,\"paymentMethod\":\"BANK_TRANSFER\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/sales/" + credit + "/payments").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.amount == 500)].accountId").value(org.hamcrest.Matchers.contains((int) momo)));

        // A deactivated account can't be chosen any more.
        mockMvc.perform(put("/api/payment-accounts/" + bank).header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"BANK_TRANSFER\",\"provider\":\"Bank of Kigali\",\"accountNumber\":\"BK-" + TS + "\",\"active\":false}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/sales/" + credit + "/payments").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100,\"paymentMethod\":\"BANK_TRANSFER\",\"accountId\":" + bank + "}"))
                .andExpect(status().isConflict());
    }

    // One sale paid several ways at once: part by mobile money, the rest in cash.
    @Test
    @org.junit.jupiter.api.Order(75)
    void splitPayment_cashAndMobileMoney_recordedAtOnce() throws Exception {
        long momo = receivingAccountIds.get(0);
        String head = "{\"customerId\":" + customerId + ",\"warehouseId\":" + warehouseId + ",\"paymentType\":\"%s\",\"paidWith\":[%s]"
                + ",\"lines\":[{\"productId\":" + productId + ",\"quantity\":1,\"unitPrice\":1000}]}"; // total 1180
        String momo500 = "{\"method\":\"MOBILE_MONEY\",\"accountId\":" + momo + ",\"amount\":500}";

        // Cash sale: 500 by MoMo + the rest (680) in cash.
        long sale = completeSale(head.formatted("CASH", momo500 + ",{\"method\":\"CASH\"}"));
        assertEquals(0, new BigDecimal("500").compareTo(debitTo(sale, "1010")));
        assertEquals(0, new BigDecimal("680").compareTo(debitTo(sale, "1000")));
        mockMvc.perform(get("/api/sales/" + sale).header("Authorization", "Bearer " + adminToken))
                .andExpect(jsonPath("$.data.paidWith.length()").value(2))
                .andExpect(jsonPath("$.data.paidWith[1].method").value("CASH"))
                .andExpect(jsonPath("$.data.paidWith[1].amount").value(680));

        // Not adding up to the total, two lines without an amount, or a MoMo line without its number: refused.
        for (String bad : new String[]{
                momo500 + ",{\"method\":\"CASH\",\"amount\":600}",
                "{\"method\":\"CASH\"},{\"method\":\"MOBILE_MONEY\",\"accountId\":" + momo + "}",
                "{\"method\":\"MOBILE_MONEY\",\"amount\":500},{\"method\":\"CASH\"}"}) {
            mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON).content(head.formatted("CASH", bad)))
                    .andExpect(status().isConflict());
        }

        // Partial: 300 cash + 500 MoMo now, 380 on account. Each part becomes its own payment.
        BigDecimal before = customerRepository.findById(customerId).orElseThrow().getCurrentBalance();
        long partial = completeSale(head.formatted("CREDIT", momo500 + ",{\"method\":\"CASH\",\"amount\":300}"));
        assertEquals(0, new BigDecimal("800").compareTo(saleRepository.findById(partial).orElseThrow().getDepositAmount()));
        assertEquals(2, salePaymentRepository.findBySaleIdOrderByPaymentDateDesc(partial).size());
        assertEquals(0, before.add(new BigDecimal("380")).compareTo(customerRepository.findById(customerId).orElseThrow().getCurrentBalance()));
        // Paying everything now isn't a partial payment.
        mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(head.formatted("CREDIT", momo500 + ",{\"method\":\"CASH\",\"amount\":680}"))).andExpect(status().isConflict());
    }

    private long addReceivingAccount(String method, String provider, String number) throws Exception {
        String res = mockMvc.perform(post("/api/payment-accounts").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"method\":\"" + method + "\",\"provider\":\"" + provider + "\",\"accountNumber\":\"" + number + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(res).at("/data/id").asLong();
        receivingAccountIds.add(id);
        return id;
    }

    private long completeSale(String body) throws Exception {
        String created = mockMvc.perform(post("/api/sales").header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(created).at("/data/id").asLong();
        extraSaleIds.add(id);
        mockMvc.perform(patch("/api/sales/" + id + "/confirm").header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
        mockMvc.perform(patch("/api/sales/" + id + "/complete").header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
        return id;
    }

    private BigDecimal debitTo(long saleId, String accountCode) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(l.debit_amount), 0) FROM journal_entry_lines l "
                + "JOIN journal_entries e ON e.id = l.journal_entry_id JOIN accounts a ON a.id = l.account_id "
                + "WHERE e.source_type = 'SALE' AND e.source_id = ? AND a.code = ?", BigDecimal.class, saleId, accountCode);
    }

    private static String saleJson(Long custId, Long whId, String paymentType, Long prodId, Number qty) {
        return "{\"customerId\":" + custId + ",\"warehouseId\":" + whId
                + ",\"paymentType\":\"" + paymentType + "\",\"lines\":[{\"productId\":" + prodId
                + ",\"quantity\":" + qty + "}]}";
    }
}
