package com.company.tai.returns;

import com.company.tai.accounting.repository.JournalEntryRepository;
import com.company.tai.inventory.repository.StockItemRepository;
import com.company.tai.returns.repository.SalesReturnRepository;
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
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Full reversal of a COMPLETED sale (POST /api/sales/{id}/reverse), against the dev Postgres
 * database — same conventions as ReturnsIntegrationTest. Rows created here are removed in
 * {@link #cleanup()}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SaleReversalIntegrationTest {

    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private SaleRepository saleRepository;
    @Autowired private SalePaymentRepository salePaymentRepository;
    @Autowired private SalesReturnRepository salesReturnRepository;
    @Autowired private JournalEntryRepository journalEntryRepository;
    @Autowired private StockItemRepository stockItemRepository;

    private static final long TS = System.currentTimeMillis() / 1000;
    private static final String ADMIN_EMAIL = "reversal-e2e-admin-" + TS + "@tai.local";
    private static final String STAFF_EMAIL = "reversal-e2e-staff-" + TS + "@tai.local";

    private static String adminToken;
    private static String staffToken;
    private static Long productId;
    private static Long warehouseId;
    private static Long customerId;
    private static Long cashSaleId;
    private static Long creditSaleId;
    private static Long creditSaleLineId;
    private static Long quotationId;
    private static BigDecimal stockBeforeSales;

    private static final List<String> documentNumbers = new ArrayList<>();

    @AfterAll
    void cleanup() {
        journalEntryRepository.findAll().stream()
                .filter(je -> je.getReference() != null && (documentNumbers.contains(je.getReference())
                        || je.getReference().equals("Sale #" + cashSaleId) || je.getReference().equals("Sale #" + creditSaleId)))
                .forEach(journalEntryRepository::delete);
        salesReturnRepository.findAll().stream()
                .filter(r -> r.getSale().getId().equals(cashSaleId) || r.getSale().getId().equals(creditSaleId))
                .forEach(salesReturnRepository::delete);
        if (creditSaleId != null) salePaymentRepository.findBySaleIdOrderByPaymentDateDesc(creditSaleId).forEach(salePaymentRepository::delete);
        for (Long id : new Long[]{cashSaleId, creditSaleId, quotationId}) {
            if (id != null) saleRepository.findById(id).ifPresent(saleRepository::delete);
        }
        if (customerId != null) customerRepository.findById(customerId).ifPresent(customerRepository::delete);
        userRepository.findByEmail(ADMIN_EMAIL).ifPresent(u -> { u.setActive(false); userRepository.save(u); });
        userRepository.findByEmail(STAFF_EMAIL).ifPresent(u -> { u.setActive(false); userRepository.save(u); });
    }

    @Test
    @Order(1)
    void setup() throws Exception {
        adminToken = registerAndLogin(ADMIN_EMAIL, "ADMIN");
        staffToken = registerAndLogin(STAFF_EMAIL, null);

        var stockItem = stockItemRepository.findAll().stream()
                .filter(si -> si.getQuantity().compareTo(BigDecimal.valueOf(50)) > 0)
                .findFirst().orElseThrow(() -> new IllegalStateException("No stock item with enough quantity to test against"));
        productId = stockItem.getProduct().getId();
        warehouseId = stockItem.getWarehouse().getId();
        stockBeforeSales = stock();

        customerId = data(postAs("/api/customers", adminToken,
                "{\"name\":\"reversal-cust-" + TS + "\",\"creditLimit\":100000000,\"customerCategory\":\"RETAIL\"}")).at("/id").asLong();

        cashSaleId = data(postAs("/api/sales", adminToken, saleJson("CASH", 3))).at("/id").asLong();
        completeSale(cashSaleId);

        JsonNode creditSale = data(postAs("/api/sales", adminToken, saleJson("CREDIT", 4)));
        creditSaleId = creditSale.at("/id").asLong();
        creditSaleLineId = creditSale.at("/lines/0/id").asLong();
        completeSale(creditSaleId);

        quotationId = data(postAs("/api/sales", adminToken, saleJson("CASH", 1))).at("/id").asLong();
    }

    // ---------- rejections ----------

    @Test
    @Order(10)
    void reverse_requiresAdminOrManager_andAuth() throws Exception {
        mockMvc.perform(post("/api/sales/" + cashSaleId + "/reverse").contentType(MediaType.APPLICATION_JSON)
                        .content(reverseJson("CASH")))
                .andExpect(status().isUnauthorized());
        postAs("/api/sales/" + cashSaleId + "/reverse", staffToken, reverseJson("CASH")).andExpect(status().isForbidden());
        getAs("/api/sales/" + cashSaleId + "/reversal-preview", staffToken).andExpect(status().isForbidden());
    }

    @Test
    @Order(11)
    void reverse_invalidRequests_rejected() throws Exception {
        postAs("/api/sales/999999999/reverse", adminToken, reverseJson("CASH")).andExpect(status().isNotFound());
        postAs("/api/sales/" + quotationId + "/reverse", adminToken, reverseJson("CASH")).andExpect(status().isConflict());
        postAs("/api/sales/" + cashSaleId + "/reverse", adminToken, "{\"refundMethod\":\"CASH\"}").andExpect(status().isBadRequest());
        // A CASH sale was paid in full, so the refund method is mandatory — and account credit isn't a refund.
        postAs("/api/sales/" + cashSaleId + "/reverse", adminToken, "{\"reason\":\"x\"}").andExpect(status().isConflict());
        postAs("/api/sales/" + cashSaleId + "/reverse", adminToken, reverseJson("ACCOUNT_CREDIT")).andExpect(status().isConflict());
        assertEquals("COMPLETED", saleRepository.findById(cashSaleId).orElseThrow().getStatus().name());
    }

    // ---------- CASH sale ----------

    @Test
    @Order(20)
    void cashSale_previewMatchesSaleTotal() throws Exception {
        JsonNode sale = data(getAs("/api/sales/" + cashSaleId, adminToken));
        JsonNode preview = data(getAs("/api/sales/" + cashSaleId + "/reversal-preview", adminToken));
        assertEquals(0, dec(sale, "/totalAmount").setScale(2, RoundingMode.HALF_UP).compareTo(dec(preview, "/totalAmount")));
        assertEquals(0, BigDecimal.ZERO.compareTo(dec(preview, "/creditedAmount")));
        assertEquals(0, dec(preview, "/totalAmount").compareTo(dec(preview, "/refundAmount")));
        assertTrue(preview.at("/refundRequired").asBoolean());
        assertEquals(3, preview.at("/lines/0/quantity").asInt());
    }

    @Test
    @Order(21)
    void cashSale_reverse_restocksRefundsAndMarksReversed() throws Exception {
        BigDecimal stockBefore = stock();
        JsonNode sale = data(getAs("/api/sales/" + cashSaleId, adminToken));

        JsonNode reversal = data(postAs("/api/sales/" + cashSaleId + "/reverse", adminToken, reverseJson("CASH")));
        String number = reversal.at("/returnNumber").asText();
        documentNumbers.add(number);
        assertTrue(number.matches("CN-\\d{6}"));
        assertTrue(reversal.at("/reversal").asBoolean());
        assertEquals(0, dec(reversal, "/totalAmount").compareTo(dec(reversal, "/refundedAmount")));

        assertEquals("REVERSED", data(getAs("/api/sales/" + cashSaleId, adminToken)).at("/status").asText());
        assertEquals(0, stockBefore.add(BigDecimal.valueOf(3)).compareTo(stock()), "All sold goods go back to stock");

        JsonNode entry = journalEntryFor(number);
        assertEquals(0, dec(entry, "/totalDebit").compareTo(dec(entry, "/totalCredit")));
        assertEquals(0, dec(sale, "/subtotal").setScale(2, RoundingMode.HALF_UP).compareTo(amountOn(entry, "4100", "debitAmount")));
        assertEquals(0, dec(sale, "/vatAmount").compareTo(amountOn(entry, "2100", "debitAmount")));
        assertEquals(0, dec(reversal, "/totalAmount").compareTo(amountOn(entry, "1000", "creditAmount")));

        // The invoice survives the reversal, with nothing left owing.
        JsonNode invoice = data(getAs("/api/sales/" + cashSaleId + "/invoice", adminToken));
        assertEquals("REVERSED", invoice.at("/sale/status").asText());
        assertEquals(0, BigDecimal.ZERO.compareTo(dec(invoice, "/balanceDue").setScale(2, RoundingMode.HALF_UP)));
    }

    @Test
    @Order(22)
    void reversedSale_cannotBeReversedReturnedPaidOrCancelled() throws Exception {
        postAs("/api/sales/" + cashSaleId + "/reverse", adminToken, reverseJson("CASH")).andExpect(status().isConflict());
        getAs("/api/sales/" + cashSaleId + "/reversal-preview", adminToken).andExpect(status().isConflict());
        long lineId = data(getAs("/api/sales/" + cashSaleId, adminToken)).at("/lines/0/id").asLong();
        postAs("/api/sales/" + cashSaleId + "/returns", adminToken,
                "{\"refundMethod\":\"CASH\",\"reason\":\"x\",\"lines\":[{\"saleLineId\":" + lineId + ",\"quantity\":1,\"condition\":\"RESTOCK\"}]}")
                .andExpect(status().isConflict());
        postAs("/api/sales/" + cashSaleId + "/payments", adminToken, "{\"amount\":1,\"paymentMethod\":\"CASH\"}").andExpect(status().isConflict());
        mockMvc.perform(patch("/api/sales/" + cashSaleId + "/cancel").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/sales").param("status", "REVERSED").param("customerId", String.valueOf(customerId))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1));
    }

    // ---------- CREDIT sale, part-returned and part-paid ----------

    @Test
    @Order(30)
    void creditSale_partReturnThenPartPayment_reverseSplitsSettlement() throws Exception {
        // Return 1 of 4 against the account first, then pay part of what's left.
        JsonNode ret = data(postAs("/api/sales/" + creditSaleId + "/returns", adminToken,
                "{\"refundMethod\":\"ACCOUNT_CREDIT\",\"reason\":\"one damaged\",\"lines\":[{\"saleLineId\":" + creditSaleLineId
                        + ",\"quantity\":1,\"condition\":\"DAMAGED\"}]}"));
        documentNumbers.add(ret.at("/returnNumber").asText());

        BigDecimal owedBeforePayment = dec(data(getAs("/api/sales/" + creditSaleId + "/invoice", adminToken)), "/balanceDue")
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal paid = owedBeforePayment.divide(BigDecimal.valueOf(3), 2, RoundingMode.DOWN);
        postAs("/api/sales/" + creditSaleId + "/payments", adminToken, "{\"amount\":" + paid + ",\"paymentMethod\":\"CASH\"}")
                .andExpect(status().isOk());

        JsonNode preview = data(getAs("/api/sales/" + creditSaleId + "/reversal-preview", adminToken));
        assertEquals(3, preview.at("/lines/0/quantity").asInt(), "Only the 3 not already returned are reversed");
        assertEquals(0, paid.compareTo(dec(preview, "/refundAmount")), "What the customer paid is refunded");
        assertEquals(0, owedBeforePayment.subtract(paid).compareTo(dec(preview, "/creditedAmount")), "What they still owe is cleared");

        // Money was paid, so a refund method is required.
        postAs("/api/sales/" + creditSaleId + "/reverse", adminToken, "{\"reason\":\"x\"}").andExpect(status().isConflict());

        JsonNode reversal = data(postAs("/api/sales/" + creditSaleId + "/reverse", adminToken, reverseJson("BANK_TRANSFER")));
        String number = reversal.at("/returnNumber").asText();
        documentNumbers.add(number);
        assertEquals(0, dec(preview, "/creditedAmount").compareTo(dec(reversal, "/creditedAmount")));
        assertEquals(0, paid.compareTo(dec(reversal, "/refundedAmount")));

        JsonNode entry = journalEntryFor(number);
        assertEquals(0, dec(entry, "/totalDebit").compareTo(dec(entry, "/totalCredit")));
        assertEquals(0, dec(reversal, "/creditedAmount").compareTo(amountOn(entry, "1100", "creditAmount")));
        assertEquals(0, paid.compareTo(amountOn(entry, "1010", "creditAmount")));
    }

    @Test
    @Order(31)
    void creditSale_afterReversal_everythingNetsToZero() throws Exception {
        assertEquals(0, BigDecimal.ZERO.compareTo(customerRepository.findById(customerId).orElseThrow().getCurrentBalance()),
                "Customer owes nothing once both sales are reversed");

        JsonNode statement = data(getAs("/api/customers/" + customerId + "/statement", adminToken));
        JsonNode last = statement.get(statement.size() - 1);
        assertEquals(0, BigDecimal.ZERO.compareTo(dec(last, "/runningBalance")));
        assertTrue(last.at("/description").asText().startsWith("Reversal credit note"));

        // The credit notes on the sale add up to exactly the sale: revenue and VAT net to zero.
        JsonNode sale = data(getAs("/api/sales/" + creditSaleId, adminToken));
        JsonNode notes = data(getAs("/api/sales/" + creditSaleId + "/returns", adminToken));
        BigDecimal notesSubtotal = BigDecimal.ZERO;
        BigDecimal notesVat = BigDecimal.ZERO;
        for (JsonNode n : notes) {
            notesSubtotal = notesSubtotal.add(dec(n, "/subtotal"));
            notesVat = notesVat.add(dec(n, "/vatAmount"));
        }
        assertEquals(0, dec(sale, "/subtotal").setScale(2, RoundingMode.HALF_UP).compareTo(notesSubtotal));
        assertEquals(0, dec(sale, "/vatAmount").compareTo(notesVat));

        JsonNode invoice = data(getAs("/api/sales/" + creditSaleId + "/invoice", adminToken));
        assertEquals(0, BigDecimal.ZERO.compareTo(dec(invoice, "/balanceDue").setScale(2, RoundingMode.HALF_UP)));
    }

    @Test
    @Order(32)
    void stock_backToWhereItStarted_exceptTheDamagedUnit() throws Exception {
        // 3 + 4 sold; 3 + 3 restocked by reversals; 1 returned DAMAGED stays out.
        assertEquals(0, stockBeforeSales.subtract(BigDecimal.ONE).compareTo(stock()));
        assertFalse(salesReturnRepository.findBySaleIdOrderByCreatedAtAsc(creditSaleId).get(0).isReversal());
    }

    // ---------- helpers ----------

    private String registerAndLogin(String email, String extraRole) throws Exception {
        String body = "{\"fullName\":\"Reversal E2E\",\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}";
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

    private ResultActions getAs(String url, String token) throws Exception {
        return mockMvc.perform(get(url).header("Authorization", "Bearer " + token));
    }

    private JsonNode data(ResultActions result) throws Exception {
        String body = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private void completeSale(Long saleId) throws Exception {
        mockMvc.perform(patch("/api/sales/" + saleId + "/confirm").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/sales/" + saleId + "/complete").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    private JsonNode journalEntryFor(String reference) throws Exception {
        JsonNode page = data(getAs("/api/journal-entries?sourceType=SALES_RETURN&search=" + reference, adminToken));
        assertEquals(1, page.at("/totalElements").asInt(), "Exactly one journal entry for " + reference);
        return page.at("/content/0");
    }

    private static BigDecimal amountOn(JsonNode entry, String accountCode, String side) {
        BigDecimal sum = BigDecimal.ZERO;
        for (JsonNode line : entry.at("/lines")) {
            if (accountCode.equals(line.at("/accountCode").asText())) sum = sum.add(new BigDecimal(line.at("/" + side).asText()));
        }
        return sum;
    }

    private static BigDecimal dec(JsonNode node, String path) {
        return new BigDecimal(node.at(path).asText());
    }

    private BigDecimal stock() {
        return stockItemRepository.findByProductIdAndWarehouseId(productId, warehouseId).orElseThrow().getQuantity();
    }

    private static String saleJson(String paymentType, int qty) {
        return "{\"customerId\":" + customerId + ",\"warehouseId\":" + warehouseId + ",\"paymentType\":\"" + paymentType
                + "\",\"lines\":[{\"productId\":" + productId + ",\"quantity\":" + qty + "}]}";
    }

    private static String reverseJson(String refundMethod) {
        return "{\"refundMethod\":\"" + refundMethod + "\",\"reason\":\"Recorded against the wrong customer\"}";
    }
}
