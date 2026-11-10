package com.company.tai.returns;

import com.company.tai.accounting.repository.JournalEntryRepository;
import com.company.tai.inventory.repository.StockItemRepository;
import com.company.tai.purchasing.repository.PurchaseOrderRepository;
import com.company.tai.purchasing.repository.SupplierPaymentRepository;
import com.company.tai.purchasing.repository.SupplierRepository;
import com.company.tai.returns.repository.PurchaseReturnRepository;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Customer returns (credit notes) and returns to suppliers (debit notes), driven through the real
 * HTTP endpoints against the dev Postgres database — same conventions as SalesDomainIntegrationTest.
 * Rows created here are removed in {@link #cleanup()}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReturnsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private SaleRepository saleRepository;
    @Autowired private SalePaymentRepository salePaymentRepository;
    @Autowired private SupplierRepository supplierRepository;
    @Autowired private PurchaseOrderRepository purchaseOrderRepository;
    @Autowired private SupplierPaymentRepository supplierPaymentRepository;
    @Autowired private SalesReturnRepository salesReturnRepository;
    @Autowired private PurchaseReturnRepository purchaseReturnRepository;
    @Autowired private JournalEntryRepository journalEntryRepository;
    @Autowired private StockItemRepository stockItemRepository;

    private static final long TS = System.currentTimeMillis() / 1000;
    private static final String ADMIN_EMAIL = "returns-e2e-admin-" + TS + "@tai.local";
    private static final String STAFF_EMAIL = "returns-e2e-staff-" + TS + "@tai.local";

    private static String adminToken;
    private static String staffToken;

    private static Long productId;
    private static Long warehouseId;
    private static Long customerId;
    private static Long supplierId;

    private static Long cashSaleId;
    private static Long cashSaleLineId;
    private static Long creditSaleId;
    private static Long creditSaleLineId;
    private static Long quotationId;
    private static Long poId;
    private static Long poLineId;

    private static final List<String> documentNumbers = new ArrayList<>();

    @AfterAll
    void cleanup() {
        // Journal entries first: they reference the test admin as created_by.
        journalEntryRepository.findAll().stream()
                .filter(je -> je.getReference() != null && (documentNumbers.contains(je.getReference())
                        || je.getReference().equals("Sale #" + cashSaleId) || je.getReference().equals("Sale #" + creditSaleId)
                        || je.getReference().equals("PO #" + poId)))
                .forEach(journalEntryRepository::delete);
        salesReturnRepository.findAll().stream()
                .filter(r -> r.getSale().getId().equals(cashSaleId) || r.getSale().getId().equals(creditSaleId))
                .forEach(salesReturnRepository::delete);
        purchaseReturnRepository.findAll().stream()
                .filter(r -> r.getPurchaseOrder().getId().equals(poId))
                .forEach(purchaseReturnRepository::delete);
        if (creditSaleId != null) salePaymentRepository.findBySaleIdOrderByPaymentDateDesc(creditSaleId).forEach(salePaymentRepository::delete);
        if (poId != null) supplierPaymentRepository.findByPurchaseOrderIdOrderByPaymentDateDesc(poId).forEach(supplierPaymentRepository::delete);
        for (Long id : new Long[]{cashSaleId, creditSaleId, quotationId}) {
            if (id != null) saleRepository.findById(id).ifPresent(saleRepository::delete);
        }
        if (poId != null) purchaseOrderRepository.findById(poId).ifPresent(purchaseOrderRepository::delete);
        if (customerId != null) customerRepository.findById(customerId).ifPresent(customerRepository::delete);
        if (supplierId != null) supplierRepository.findById(supplierId).ifPresent(supplierRepository::delete);
        // Left in place but deactivated: stock_adjustments rows written by these flows keep
        // pointing at them (same as the other integration tests).
        userRepository.findByEmail(ADMIN_EMAIL).ifPresent(u -> { u.setActive(false); userRepository.save(u); });
        userRepository.findByEmail(STAFF_EMAIL).ifPresent(u -> { u.setActive(false); userRepository.save(u); });
    }

    // ---------- setup ----------

    @Test
    @Order(1)
    void setup() throws Exception {
        adminToken = registerAndLogin(ADMIN_EMAIL, "ADMIN");
        // Processing returned stock is storekeeper work.
        staffToken = registerAndLogin(STAFF_EMAIL, "STOREKEEPER");

        var stockItem = stockItemRepository.findAll().stream()
                .filter(si -> si.getQuantity().compareTo(BigDecimal.valueOf(50)) > 0)
                .findFirst().orElseThrow(() -> new IllegalStateException("No stock item with enough quantity to test against"));
        productId = stockItem.getProduct().getId();
        warehouseId = stockItem.getWarehouse().getId();

        customerId = data(postAs("/api/customers", adminToken,
                "{\"name\":\"returns-cust-" + TS + "\",\"creditLimit\":100000000,\"customerCategory\":\"RETAIL\"}"))
                .at("/id").asLong();
        supplierId = data(postAs("/api/suppliers", adminToken, "{\"name\":\"returns-supp-" + TS + "\"}")).at("/id").asLong();

        // CASH sale of 5, completed.
        JsonNode cashSale = data(postAs("/api/sales", adminToken, saleJson("CASH", 5)));
        cashSaleId = cashSale.at("/id").asLong();
        cashSaleLineId = cashSale.at("/lines/0/id").asLong();
        completeSale(cashSaleId);

        // CREDIT sale of 4, completed, nothing paid yet.
        JsonNode creditSale = data(postAs("/api/sales", adminToken, saleJson("CREDIT", 4)));
        creditSaleId = creditSale.at("/id").asLong();
        creditSaleLineId = creditSale.at("/lines/0/id").asLong();
        completeSale(creditSaleId);

        // A quotation that is never completed.
        quotationId = data(postAs("/api/sales", adminToken, saleJson("CASH", 1))).at("/id").asLong();

        // CREDIT PO: 10 ordered at 100.00, 6 received.
        JsonNode po = data(postAs("/api/purchase-orders", adminToken,
                "{\"supplierId\":" + supplierId + ",\"warehouseId\":" + warehouseId + ",\"paymentType\":\"CREDIT\","
                        + "\"lines\":[{\"productId\":" + productId + ",\"quantityOrdered\":10,\"unitCost\":100}]}"));
        poId = po.at("/id").asLong();
        poLineId = po.at("/lines/0/id").asLong();
        mockMvc.perform(patch("/api/purchase-orders/" + poId + "/submit").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        postAs("/api/purchase-orders/" + poId + "/receive", adminToken,
                "{\"lines\":[{\"lineId\":" + poLineId + ",\"quantityReceived\":6}]}").andExpect(status().isOk());
    }

    // ---------- Customer returns: validation ----------

    @Test
    @Order(10)
    void salesReturn_noAuth_unauthorized() throws Exception {
        mockMvc.perform(post("/api/sales/" + cashSaleId + "/returns").contentType(MediaType.APPLICATION_JSON)
                        .content(salesReturnJson("CASH", cashSaleLineId, 1, "RESTOCK")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @Order(11)
    void salesReturn_missingReasonOrLines_badRequest() throws Exception {
        postAs("/api/sales/" + cashSaleId + "/returns", adminToken,
                "{\"refundMethod\":\"CASH\",\"lines\":[{\"saleLineId\":" + cashSaleLineId + ",\"quantity\":1,\"condition\":\"RESTOCK\"}]}")
                .andExpect(status().isBadRequest());
        postAs("/api/sales/" + cashSaleId + "/returns", adminToken, "{\"refundMethod\":\"CASH\",\"reason\":\"x\",\"lines\":[]}")
                .andExpect(status().isBadRequest());
        postAs("/api/sales/" + cashSaleId + "/returns", adminToken, salesReturnJson("CASH", cashSaleLineId, 0, "RESTOCK"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Order(12)
    void salesReturn_unknownSaleOrLine_notFound() throws Exception {
        postAs("/api/sales/999999999/returns", adminToken, salesReturnJson("CASH", cashSaleLineId, 1, "RESTOCK"))
                .andExpect(status().isNotFound());
        postAs("/api/sales/" + cashSaleId + "/returns", adminToken, salesReturnJson("CASH", creditSaleLineId, 1, "RESTOCK"))
                .andExpect(status().isNotFound());
    }

    @Test
    @Order(13)
    void salesReturn_notCompleted_futureDate_duplicateLine_accountCreditOnCash_areRejected() throws Exception {
        long quotationLineId = data(getAs("/api/sales/" + quotationId, adminToken)).at("/lines/0/id").asLong();
        postAs("/api/sales/" + quotationId + "/returns", adminToken, salesReturnJson("CASH", quotationLineId, 1, "RESTOCK"))
                .andExpect(status().isConflict());

        postAs("/api/sales/" + cashSaleId + "/returns", adminToken,
                "{\"refundMethod\":\"CASH\",\"reason\":\"x\",\"returnDate\":\"" + LocalDate.now().plusDays(1) + "\","
                        + "\"lines\":[{\"saleLineId\":" + cashSaleLineId + ",\"quantity\":1,\"condition\":\"RESTOCK\"}]}")
                .andExpect(status().isConflict());

        postAs("/api/sales/" + cashSaleId + "/returns", adminToken,
                "{\"refundMethod\":\"CASH\",\"reason\":\"x\",\"lines\":["
                        + "{\"saleLineId\":" + cashSaleLineId + ",\"quantity\":1,\"condition\":\"RESTOCK\"},"
                        + "{\"saleLineId\":" + cashSaleLineId + ",\"quantity\":1,\"condition\":\"DAMAGED\"}]}")
                .andExpect(status().isConflict());

        postAs("/api/sales/" + cashSaleId + "/returns", adminToken, salesReturnJson("ACCOUNT_CREDIT", cashSaleLineId, 1, "RESTOCK"))
                .andExpect(status().isConflict());

        assertTrue(salesReturnRepository.findBySaleIdOrderByCreatedAtAsc(cashSaleId).isEmpty(), "Rejected returns must not be saved");
    }

    @Test
    @Order(14)
    void manualStockAdjustment_cannotFakeAReturn() throws Exception {
        postAs("/api/stock/adjustments", adminToken,
                "{\"productId\":" + productId + ",\"warehouseId\":" + warehouseId + ",\"adjustmentType\":\"RETURN_IN\",\"quantity\":1}")
                .andExpect(status().isConflict());
    }

    // ---------- Customer returns: CASH sale ----------

    @Test
    @Order(20)
    void salesReturn_restock_byStorekeeper_refundsCashRestocksAndPostsBalancedEntry() throws Exception {
        BigDecimal stockBefore = stock();
        JsonNode sale = data(getAs("/api/sales/" + cashSaleId, adminToken));
        BigDecimal unitPrice = new BigDecimal(sale.at("/lines/0/unitPrice").asText());

        JsonNode ret = data(postAs("/api/sales/" + cashSaleId + "/returns", staffToken, salesReturnJson("CASH", cashSaleLineId, 2, "RESTOCK")));
        String number = ret.at("/returnNumber").asText();
        documentNumbers.add(number);
        assertTrue(number.matches("CN-\\d{6}"), "Credit note number format: " + number);

        BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(2)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal vat = subtotal.multiply(new BigDecimal("0.18")).setScale(2, RoundingMode.HALF_UP);
        assertEquals(0, subtotal.compareTo(dec(ret, "/subtotal")));
        assertEquals(0, subtotal.add(vat).compareTo(dec(ret, "/totalAmount")));
        assertEquals(sale.at("/invoiceNumber").asText(), ret.at("/saleInvoiceNumber").asText());

        assertEquals(0, stockBefore.add(BigDecimal.valueOf(2)).compareTo(stock()), "RESTOCK items go back into the sale's warehouse");

        JsonNode entry = journalEntryFor("SALES_RETURN", number);
        assertEquals(0, dec(entry, "/totalDebit").compareTo(dec(entry, "/totalCredit")));
        assertEquals(0, subtotal.compareTo(amountOn(entry, "4100", "debitAmount")), "Net value debited to Sales Returns");
        assertEquals(0, vat.compareTo(amountOn(entry, "2100", "debitAmount")), "Output VAT reversed");
        assertEquals(0, subtotal.add(vat).compareTo(amountOn(entry, "1000", "creditAmount")), "Cash refunded");
        assertTrue(amountOn(entry, "1200", "debitAmount").compareTo(BigDecimal.ZERO) >= 0);
        assertEquals(0, amountOn(entry, "1200", "debitAmount").compareTo(amountOn(entry, "5000", "creditAmount")),
                "Restocked cost moves from COGS back to Inventory");
    }

    @Test
    @Order(21)
    void salesReturn_damaged_doesNotRestock_andWritesOffCost() throws Exception {
        BigDecimal stockBefore = stock();
        JsonNode ret = data(postAs("/api/sales/" + cashSaleId + "/returns", adminToken,
                salesReturnJson("MOBILE_MONEY", cashSaleLineId, 1, "DAMAGED")));
        String number = ret.at("/returnNumber").asText();
        documentNumbers.add(number);
        assertEquals(0, stockBefore.compareTo(stock()), "DAMAGED items must not re-enter sellable stock");

        JsonNode entry = journalEntryFor("SALES_RETURN", number);
        assertEquals(0, dec(entry, "/totalDebit").compareTo(dec(entry, "/totalCredit")));
        assertEquals(0, amountOn(entry, "5200", "debitAmount").compareTo(amountOn(entry, "5000", "creditAmount")),
                "Damaged cost is written off to Shrinkage instead of Inventory");
        assertEquals(0, BigDecimal.ZERO.compareTo(amountOn(entry, "1200", "debitAmount")));
        assertEquals(0, dec(ret, "/totalAmount").compareTo(amountOn(entry, "1010", "creditAmount")), "Mobile money refunds go through Bank");
    }

    @Test
    @Order(22)
    void salesReturn_moreThanRemaining_rejected_thenExactRemainderAccepted() throws Exception {
        // 5 sold, 3 already returned: 3 more is too many, 2 is exactly right.
        postAs("/api/sales/" + cashSaleId + "/returns", adminToken, salesReturnJson("CASH", cashSaleLineId, 3, "RESTOCK"))
                .andExpect(status().isConflict());
        JsonNode ret = data(postAs("/api/sales/" + cashSaleId + "/returns", adminToken, salesReturnJson("CASH", cashSaleLineId, 2, "RESTOCK")));
        documentNumbers.add(ret.at("/returnNumber").asText());
        postAs("/api/sales/" + cashSaleId + "/returns", adminToken, salesReturnJson("CASH", cashSaleLineId, 1, "RESTOCK"))
                .andExpect(status().isConflict());

        // Credit-note numbers are sequential.
        int n = documentNumbers.size();
        long previous = Long.parseLong(documentNumbers.get(n - 2).substring(3));
        long latest = Long.parseLong(documentNumbers.get(n - 1).substring(3));
        assertEquals(previous + 1, latest, "Credit note numbers must be sequential with no gaps");

        mockMvc.perform(get("/api/sales/" + cashSaleId + "/returns").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));
        JsonNode invoice = data(getAs("/api/sales/" + cashSaleId + "/invoice", adminToken));
        assertTrue(dec(invoice, "/amountRefunded").compareTo(BigDecimal.ZERO) > 0, "Invoice shows the refunds made");
        assertEquals(0, BigDecimal.ZERO.compareTo(dec(invoice, "/balanceDue")));
    }

    // ---------- Customer returns: CREDIT sale ----------

    @Test
    @Order(30)
    void salesReturn_cashRefundOnUnpaidCreditSale_rejected() throws Exception {
        postAs("/api/sales/" + creditSaleId + "/returns", adminToken, salesReturnJson("CASH", creditSaleLineId, 1, "RESTOCK"))
                .andExpect(status().isConflict());
    }

    @Test
    @Order(31)
    void salesReturn_accountCredit_reducesCustomerBalanceInvoiceAndStatement() throws Exception {
        BigDecimal balanceBefore = customerRepository.findById(customerId).orElseThrow().getCurrentBalance();

        JsonNode ret = data(postAs("/api/sales/" + creditSaleId + "/returns", adminToken,
                salesReturnJson("ACCOUNT_CREDIT", creditSaleLineId, 1, "RESTOCK")));
        String number = ret.at("/returnNumber").asText();
        documentNumbers.add(number);
        BigDecimal total = dec(ret, "/totalAmount");

        BigDecimal balanceAfter = customerRepository.findById(customerId).orElseThrow().getCurrentBalance();
        assertEquals(0, balanceBefore.subtract(total).compareTo(balanceAfter), "Account credit reduces what the customer owes");

        JsonNode entry = journalEntryFor("SALES_RETURN", number);
        assertEquals(0, total.compareTo(amountOn(entry, "1100", "creditAmount")), "Credited against Accounts Receivable");

        JsonNode invoice = data(getAs("/api/sales/" + creditSaleId + "/invoice", adminToken));
        assertEquals(0, total.compareTo(dec(invoice, "/amountCredited")));
        assertEquals(0, dec(invoice, "/sale/totalAmount").subtract(total).compareTo(dec(invoice, "/balanceDue")));

        JsonNode statement = data(getAs("/api/customers/" + customerId + "/statement", adminToken));
        JsonNode last = statement.get(statement.size() - 1);
        assertEquals("CREDIT_NOTE", last.at("/type").asText());
        assertEquals(0, total.compareTo(dec(last, "/credit")));
        assertEquals(0, balanceAfter.compareTo(dec(last, "/runningBalance")), "Statement reconciles to the customer's balance");
    }

    @Test
    @Order(32)
    void salePayment_guardAccountsForCreditNotes() throws Exception {
        JsonNode invoice = data(getAs("/api/sales/" + creditSaleId + "/invoice", adminToken));
        BigDecimal balanceDue = dec(invoice, "/balanceDue").setScale(2, RoundingMode.HALF_UP);
        BigDecimal saleTotal = dec(invoice, "/sale/totalAmount").setScale(2, RoundingMode.HALF_UP);

        postAs("/api/sales/" + creditSaleId + "/payments", adminToken, "{\"amount\":" + saleTotal + ",\"paymentMethod\":\"CASH\"}")
                .andExpect(status().isConflict());
        postAs("/api/sales/" + creditSaleId + "/payments", adminToken, "{\"amount\":" + balanceDue + ",\"paymentMethod\":\"CASH\"}")
                .andExpect(status().isOk());

        // Fully paid now: a further account credit is impossible, but a cash refund of what was paid is fine.
        postAs("/api/sales/" + creditSaleId + "/returns", adminToken, salesReturnJson("ACCOUNT_CREDIT", creditSaleLineId, 1, "RESTOCK"))
                .andExpect(status().isConflict());
        JsonNode ret = data(postAs("/api/sales/" + creditSaleId + "/returns", adminToken, salesReturnJson("CASH", creditSaleLineId, 1, "RESTOCK")));
        documentNumbers.add(ret.at("/returnNumber").asText());
    }

    @Test
    @Order(33)
    void salesReturns_searchByCreditNoteNumberAndCustomer() throws Exception {
        String number = documentNumbers.get(0);
        mockMvc.perform(get("/api/sales-returns").param("search", number).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].returnNumber").value(number));
        mockMvc.perform(get("/api/sales-returns").param("search", "returns-cust-" + TS).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(5));
    }

    // ---------- Supplier returns ----------

    @Test
    @Order(40)
    void purchaseReturn_validation() throws Exception {
        mockMvc.perform(post("/api/purchase-orders/" + poId + "/returns").contentType(MediaType.APPLICATION_JSON)
                        .content(purchaseReturnJson("ACCOUNT_CREDIT", poLineId, 1)))
                .andExpect(status().isUnauthorized());
        postAs("/api/purchase-orders/999999999/returns", adminToken, purchaseReturnJson("ACCOUNT_CREDIT", poLineId, 1))
                .andExpect(status().isNotFound());
        postAs("/api/purchase-orders/" + poId + "/returns", adminToken, purchaseReturnJson("ACCOUNT_CREDIT", 999999999L, 1))
                .andExpect(status().isNotFound());
        // Only 6 of 10 were received.
        postAs("/api/purchase-orders/" + poId + "/returns", adminToken, purchaseReturnJson("ACCOUNT_CREDIT", poLineId, 7))
                .andExpect(status().isConflict());
        // Nothing has been paid on this CREDIT PO, so there is nothing for the supplier to refund.
        postAs("/api/purchase-orders/" + poId + "/returns", adminToken, purchaseReturnJson("CASH", poLineId, 1))
                .andExpect(status().isConflict());
    }

    @Test
    @Order(41)
    void purchaseReturn_accountCredit_removesStockReducesPayableAndPostsBalancedEntry() throws Exception {
        BigDecimal stockBefore = stock();
        JsonNode ret = data(postAs("/api/purchase-orders/" + poId + "/returns", staffToken, purchaseReturnJson("ACCOUNT_CREDIT", poLineId, 2)));
        String number = ret.at("/returnNumber").asText();
        documentNumbers.add(number);
        assertTrue(number.matches("DN-\\d{6}"), "Debit note number format: " + number);
        assertEquals(0, new BigDecimal("200.00").compareTo(dec(ret, "/subtotal")));
        assertEquals(0, new BigDecimal("236.00").compareTo(dec(ret, "/totalAmount")));

        assertEquals(0, stockBefore.subtract(BigDecimal.valueOf(2)).compareTo(stock()), "Returned goods leave the PO's warehouse");

        JsonNode entry = journalEntryFor("PURCHASE_RETURN", number);
        assertEquals(0, dec(entry, "/totalDebit").compareTo(dec(entry, "/totalCredit")));
        assertEquals(0, new BigDecimal("236.00").compareTo(amountOn(entry, "2000", "debitAmount")), "Accounts Payable reduced");
        assertEquals(0, new BigDecimal("200.00").compareTo(amountOn(entry, "1200", "creditAmount")), "Inventory reduced at PO cost");
        assertEquals(0, new BigDecimal("36.00").compareTo(amountOn(entry, "1150", "creditAmount")), "Input VAT reversed");
    }

    @Test
    @Order(42)
    void supplierPayment_guardAccountsForDebitNotes_thenRefundAndOverReturn() throws Exception {
        // Received 6 x 100 + 18% = 708.00; debit note 236.00 -> 472.00 outstanding.
        postAs("/api/purchase-orders/" + poId + "/payments", adminToken, "{\"amount\":708.00}").andExpect(status().isConflict());
        postAs("/api/purchase-orders/" + poId + "/payments", adminToken, "{\"amount\":472.00}").andExpect(status().isOk());

        // Paid in full: account credit no longer possible, but a bank refund of 1 unit is.
        postAs("/api/purchase-orders/" + poId + "/returns", adminToken, purchaseReturnJson("ACCOUNT_CREDIT", poLineId, 1))
                .andExpect(status().isConflict());
        JsonNode ret = data(postAs("/api/purchase-orders/" + poId + "/returns", adminToken, purchaseReturnJson("BANK_TRANSFER", poLineId, 1)));
        documentNumbers.add(ret.at("/returnNumber").asText());
        JsonNode entry = journalEntryFor("PURCHASE_RETURN", ret.at("/returnNumber").asText());
        assertEquals(0, new BigDecimal("118.00").compareTo(amountOn(entry, "1010", "debitAmount")), "Supplier refund lands in Bank");

        // 6 received, 3 returned: 4 more is too many.
        postAs("/api/purchase-orders/" + poId + "/returns", adminToken, purchaseReturnJson("BANK_TRANSFER", poLineId, 4))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/purchase-orders/" + poId + "/returns").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        mockMvc.perform(get("/api/purchase-returns").param("search", "returns-supp-" + TS).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2));
    }

    // ---------- helpers ----------

    private String registerAndLogin(String email, String extraRole) throws Exception {
        String body = "{\"fullName\":\"Returns E2E\",\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}";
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
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions getAs(String url, String token) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url)
                .header("Authorization", "Bearer " + token));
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

    private JsonNode journalEntryFor(String sourceType, String reference) throws Exception {
        JsonNode page = data(getAs("/api/journal-entries?sourceType=" + sourceType + "&search=" + reference, adminToken));
        assertEquals(1, page.at("/totalElements").asInt(), "Exactly one " + sourceType + " journal entry for " + reference);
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

    private static String salesReturnJson(String refundMethod, Long saleLineId, int qty, String condition) {
        return "{\"refundMethod\":\"" + refundMethod + "\",\"reason\":\"E2E return\",\"lines\":[{\"saleLineId\":" + saleLineId
                + ",\"quantity\":" + qty + ",\"condition\":\"" + condition + "\"}]}";
    }

    private static String purchaseReturnJson(String refundMethod, Long poLineId, int qty) {
        return "{\"refundMethod\":\"" + refundMethod + "\",\"reason\":\"E2E supplier return\",\"lines\":[{\"purchaseOrderLineId\":"
                + poLineId + ",\"quantity\":" + qty + "}]}";
    }
}
