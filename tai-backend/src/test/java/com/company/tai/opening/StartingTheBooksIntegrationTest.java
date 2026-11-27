package com.company.tai.opening;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Starting the books and keeping them right: opening balances; a cash purchase paid by mobile
 * money comes out of Bank; receipts move the cost price to the average; changing a cost price
 * revalues the stock; a supplier paid by bank comes out of Bank. Stock × cost price must keep
 * matching the Inventory movements for the product throughout.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StartingTheBooksIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();

    private static final String TS = String.valueOf(System.currentTimeMillis() / 1000);
    private static String adminToken;
    private static long productId;
    private static long warehouseId;
    private static long supplierId;
    private static Long openingId;
    private static final List<Long> poIds = new ArrayList<>();

    private JsonNode call(MockHttpServletRequestBuilder req, String body) throws Exception {
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        if (adminToken != null) req.header("Authorization", "Bearer " + adminToken);
        MvcResult r = mockMvc.perform(req).andReturn();
        String s = r.getResponse().getContentAsString();
        JsonNode node = mapper.readTree(s.isEmpty() ? "{}" : s);
        ((com.fasterxml.jackson.databind.node.ObjectNode) node).put("__status", r.getResponse().getStatus());
        return node;
    }

    private static int status(JsonNode n) {
        return n.path("__status").asInt();
    }

    @BeforeAll
    void setUp() throws Exception {
        String admin = "start-admin-" + TS + "@example.com";
        long adminId = call(post("/api/auth/register"), "{\"fullName\":\"Start Admin\",\"email\":\"" + admin
                + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}").at("/data/userId").asLong();
        jdbc.update("delete from user_roles where user_id = ?", adminId);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where name = 'ADMIN'", adminId);
        JsonNode l = call(post("/api/auth/login"), "{\"email\":\"" + admin + "\",\"password\":\"Password123!\"}");
        adminToken = call(post("/api/auth/verify-otp"), "{\"challengeToken\":\"" + l.at("/data/challengeToken").asText()
                + "\",\"code\":\"" + l.at("/data/debugCode").asText() + "\"}").at("/data/accessToken").asText();
        productId = call(post("/api/products"), "{\"sku\":\"START-" + TS + "\",\"name\":\"start test bags " + TS
                + "\",\"costPrice\":1000,\"sellingPrice\":1500}").at("/data/id").asLong();
        warehouseId = jdbc.queryForObject("select id from warehouses order by id limit 1", Long.class);
        supplierId = call(post("/api/suppliers"), "{\"name\":\"start supplier " + TS + "\"}").at("/data/id").asLong();
    }

    @AfterAll
    void cleanup() {
        List<Long> entries = new ArrayList<>();
        if (openingId != null) entries.addAll(jdbc.queryForList("select journal_entry_id from opening_balances where id = ?", Long.class, openingId));
        for (Long po : poIds) entries.addAll(jdbc.queryForList("select id from journal_entries where source_type in ('PURCHASE','PAYMENT') and source_id = ?", Long.class, po));
        entries.addAll(jdbc.queryForList("select id from journal_entries where description like ?", Long.class, "Cost price of start test bags " + TS + "%"));
        if (openingId != null) jdbc.update("delete from opening_balances where id = ?", openingId);
        for (Long e : entries) {
            jdbc.update("delete from journal_entry_lines where journal_entry_id in (select id from journal_entries where id = ? or reverses_entry_id = ?)", e, e);
            jdbc.update("delete from journal_entries where reverses_entry_id = ?", e);
            jdbc.update("delete from journal_entries where id = ?", e);
        }
        for (Long po : poIds) {
            jdbc.update("delete from supplier_payments where purchase_order_id = ?", po);
            jdbc.update("delete from purchase_order_lines where purchase_order_id = ?", po);
            jdbc.update("delete from purchase_orders where id = ?", po);
        }
        jdbc.update("delete from reorder_suggestions where product_id = ?", productId);
        jdbc.update("delete from stock_anomalies where product_id = ?", productId);
        jdbc.update("delete from stock_adjustments where product_id = ?", productId);
        jdbc.update("delete from stock_items where product_id = ?", productId);
        jdbc.update("delete from products where id = ?", productId);
        jdbc.update("delete from suppliers where id = ?", supplierId);
    }

    private BigDecimal net(long entryId, String code) {
        return jdbc.queryForObject("select coalesce(sum(l.debit_amount - l.credit_amount), 0) from journal_entry_lines l "
                + "join accounts a on a.id = l.account_id where l.journal_entry_id = ? and a.code = ?", BigDecimal.class, entryId, code);
    }

    private BigDecimal costPrice() {
        return jdbc.queryForObject("select cost_price from products where id = ?", BigDecimal.class, productId);
    }

    private BigDecimal onHand() {
        return jdbc.queryForObject("select coalesce(sum(quantity), 0) from stock_items where product_id = ?", BigDecimal.class, productId);
    }

    private static void eq(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    @Test
    @Order(1)
    void openingBalances_startTheBooks() throws Exception {
        String body = "{\"asOfDate\":\"" + LocalDate.now() + "\",\"cash\":100000,\"banks\":[{\"amount\":50000}],"
                + "\"stock\":[{\"productId\":" + productId + ",\"warehouseId\":" + warehouseId + ",\"quantity\":10,\"unitCost\":1200}]}";
        JsonNode existing = call(get("/api/opening-balances"), null);
        assumeNoneYet(existing);
        JsonNode posted = call(post("/api/opening-balances"), body);
        assertEquals(200, status(posted), posted.toString());
        openingId = posted.at("/data/id").asLong();
        eq("162000", posted.at("/data/capital").decimalValue());
        long entry = posted.at("/data/journalEntryId").asLong();
        eq("100000", net(entry, "1000"));
        eq("50000", net(entry, "1010"));
        eq("12000", net(entry, "1200"));
        eq("-162000", net(entry, "3000"));
        eq("10", onHand());
        eq("1200", costPrice()); // the counted stock's cost becomes the cost price
        // Only once; and with other transactions in the books it can't be undone.
        assertEquals(409, status(call(post("/api/opening-balances"), body)));
        assertEquals(409, status(call(delete("/api/opening-balances"), null)));
    }

    private void assumeNoneYet(JsonNode status) {
        Assumptions.assumeFalse(status.at("/data/posted").asBoolean(), "opening balances already exist in this database");
    }

    @Test
    @Order(2)
    void cashPurchase_byMobileMoney_comesOutOfBank_andCostIsAveraged() throws Exception {
        JsonNode po = call(post("/api/purchase-orders"), "{\"supplierId\":" + supplierId + ",\"warehouseId\":" + warehouseId
                + ",\"paymentType\":\"CASH\",\"paidMethod\":\"MOBILE_MONEY\",\"lines\":[{\"productId\":" + productId + ",\"quantityOrdered\":10,\"unitCost\":1800}]}");
        assertEquals(200, status(po), po.toString());
        long poId = po.at("/data/id").asLong();
        poIds.add(poId);
        assertEquals("MOBILE_MONEY", po.at("/data/paidMethod").asText());
        assertEquals(200, status(call(patch("/api/purchase-orders/" + poId + "/submit"), null)));
        long lineId = po.at("/data/lines/0/id").asLong();
        BigDecimal before = onHand();
        BigDecimal oldCost = costPrice();
        assertEquals(200, status(call(post("/api/purchase-orders/" + poId + "/receive"), "{\"lines\":[{\"lineId\":" + lineId + ",\"quantityReceived\":10}]}")));
        long entry = jdbc.queryForObject("select id from journal_entries where source_type = 'PURCHASE' and source_id = ? order by id desc limit 1", Long.class, poId);
        eq("-21240", net(entry, "1010")); // 18,000 + 18% VAT, from Bank
        eq("0", net(entry, "1000"));
        // Moving average of what was on hand and what arrived.
        BigDecimal expected = before.multiply(oldCost).add(new BigDecimal("18000")).divide(before.add(BigDecimal.TEN), 2, java.math.RoundingMode.HALF_UP);
        eq(expected.toPlainString(), costPrice());
    }

    @Test
    @Order(3)
    void changingTheCostPrice_revaluesTheStock() throws Exception {
        BigDecimal qty = onHand();
        BigDecimal old = costPrice();
        JsonNode updated = call(put("/api/products/" + productId), "{\"sku\":\"START-" + TS + "\",\"name\":\"start test bags " + TS
                + "\",\"costPrice\":2000,\"sellingPrice\":2500}");
        assertEquals(200, status(updated));
        long entry = jdbc.queryForObject("select id from journal_entries where description like ? order by id desc limit 1", Long.class,
                "Cost price of start test bags " + TS + "%");
        BigDecimal change = new BigDecimal("2000").subtract(old).multiply(qty).setScale(2, java.math.RoundingMode.HALF_UP);
        eq(change.toPlainString(), net(entry, "1200"));
        eq(change.negate().toPlainString(), net(entry, "5210"));
    }

    @Test
    @Order(4)
    void supplierPaidByBank_comesOutOfBank() throws Exception {
        JsonNode po = call(post("/api/purchase-orders"), "{\"supplierId\":" + supplierId + ",\"warehouseId\":" + warehouseId
                + ",\"paymentType\":\"CREDIT\",\"lines\":[{\"productId\":" + productId + ",\"quantityOrdered\":1,\"unitCost\":2000}]}");
        long poId = po.at("/data/id").asLong();
        poIds.add(poId);
        assertTrue(po.at("/data/paidMethod").isNull());
        call(patch("/api/purchase-orders/" + poId + "/submit"), null);
        call(post("/api/purchase-orders/" + poId + "/receive"), "{\"lines\":[{\"lineId\":" + po.at("/data/lines/0/id").asLong() + ",\"quantityReceived\":1}]}");
        JsonNode paid = call(post("/api/purchase-orders/" + poId + "/payments"), "{\"amount\":2360,\"paymentMethod\":\"BANK_TRANSFER\"}");
        assertEquals(200, status(paid), paid.toString());
        assertEquals("BANK_TRANSFER", paid.at("/data/paymentMethod").asText());
        long entry = jdbc.queryForObject("select id from journal_entries where source_type = 'PAYMENT' and source_id = ? order by id desc limit 1", Long.class, poId);
        eq("-2360", net(entry, "1010"));
        eq("2360", net(entry, "2000"));
    }
}
