package com.company.tai.sales;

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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Every sale shows its profit, and a price below the minimum margin needs a manager's approval. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SaleProfitControlIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();
    private static final String TS = String.valueOf(System.currentTimeMillis() / 1000);
    private String admin;
    private String cashier;
    private long productId;
    private long customerId;
    private long warehouseId;

    private JsonNode call(String token, MockHttpServletRequestBuilder req, String body) throws Exception {
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) req.header("Authorization", "Bearer " + token);
        MvcResult r = mockMvc.perform(req).andReturn();
        String s = r.getResponse().getContentAsString();
        JsonNode node = mapper.readTree(s.isEmpty() ? "{}" : s);
        ((com.fasterxml.jackson.databind.node.ObjectNode) node).put("__status", r.getResponse().getStatus());
        return node;
    }

    private String login(String role) throws Exception {
        String email = "profit-" + role.toLowerCase() + "-" + TS + "@example.com";
        long id = call(null, post("/api/auth/register"), "{\"fullName\":\"Profit " + role + "\",\"email\":\"" + email
                + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}").at("/data/userId").asLong();
        jdbc.update("delete from user_roles where user_id = ?", id);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where name = ?", id, role);
        JsonNode l = call(null, post("/api/auth/login"), "{\"email\":\"" + email + "\",\"password\":\"Password123!\"}");
        return call(null, post("/api/auth/verify-otp"), "{\"challengeToken\":\"" + l.at("/data/challengeToken").asText()
                + "\",\"code\":\"" + l.at("/data/debugCode").asText() + "\"}").at("/data/accessToken").asText();
    }

    @BeforeAll
    void setUp() throws Exception {
        admin = login("ADMIN");
        cashier = login("SALESPERSON");
        warehouseId = jdbc.queryForObject("select id from warehouses where is_active order by id limit 1", Long.class);
        // Cost 10,000; at least a 10% margin, so the lowest price without approval is 11,111.12.
        JsonNode p = call(admin, post("/api/products"), "{\"sku\":\"PRF-" + TS + "\",\"name\":\"Profit test cement " + TS
                + "\",\"costPrice\":10000,\"sellingPrice\":12000,\"reorderLevel\":0,\"minMarginPercent\":10}");
        assertEquals(200, p.path("__status").asInt(), p.toString());
        productId = p.at("/data/id").asLong();
        assertEquals(0, new BigDecimal("10").compareTo(p.at("/data/minMarginPercent").decimalValue()));
        JsonNode stock = call(admin, post("/api/stock/adjustments"), "{\"productId\":" + productId + ",\"warehouseId\":" + warehouseId
                + ",\"adjustmentType\":\"INCREASE\",\"quantity\":100,\"reason\":\"profit test\"}");
        assertEquals(200, stock.path("__status").asInt(), stock.toString());
        customerId = call(admin, post("/api/customers"), "{\"name\":\"Profit customer " + TS + "\",\"creditLimit\":0}").at("/data/id").asLong();
    }

    private String sale(String price) {
        return "{\"customerId\":" + customerId + ",\"warehouseId\":" + warehouseId + ",\"paymentType\":\"CASH\",\"lines\":[{\"productId\":"
                + productId + ",\"quantity\":2,\"unitPrice\":" + price + ",\"discountPercent\":0}]}";
    }

    private long confirmedSale(String token, String price) throws Exception {
        JsonNode s = call(token, post("/api/sales"), sale(price));
        assertEquals(200, s.path("__status").asInt(), s.toString());
        long id = s.at("/data/id").asLong();
        assertEquals(200, call(token, patch("/api/sales/" + id + "/confirm"), null).path("__status").asInt());
        return id;
    }

    @Test
    void previewShowsProfitAndTheLowestAllowedPrice() throws Exception {
        JsonNode r = call(cashier, post("/api/sales/profit-preview"), "{\"lines\":[{\"productId\":" + productId
                + ",\"quantity\":100,\"unitPrice\":11000,\"discountPercent\":0}]}");
        assertEquals(200, r.path("__status").asInt(), r.toString());
        JsonNode line = r.at("/data/lines/0");
        assertEquals(0, new BigDecimal("1100000").compareTo(line.path("revenue").decimalValue()));
        assertEquals(0, new BigDecimal("100000").compareTo(line.path("profit").decimalValue()));
        assertEquals(0, new BigDecimal("11111.12").compareTo(line.path("minUnitPrice").decimalValue()));
        assertTrue(line.path("belowMinimum").asBoolean());
        assertTrue(r.at("/data/needsApproval").asBoolean());
        assertEquals(0, new BigDecimal("9.1").compareTo(r.at("/data/marginPercent").decimalValue()));
        // A 10% discount on 12,000 leaves 10,800: below the minimum too.
        JsonNode d = call(cashier, post("/api/sales/profit-preview"), "{\"lines\":[{\"productId\":" + productId
                + ",\"quantity\":1,\"unitPrice\":12000,\"discountPercent\":10}]}");
        assertTrue(d.at("/data/lines/0/belowMinimum").asBoolean());
    }

    @Test
    void belowMinimum_isBlockedUntilAManagerApproves() throws Exception {
        long id = confirmedSale(cashier, "11000");
        JsonNode blocked = call(cashier, patch("/api/sales/" + id + "/complete"), null);
        assertEquals(409, blocked.path("__status").asInt(), blocked.toString());
        assertTrue(blocked.path("message").asText().contains("approval"), blocked.toString());
        // Nothing moved.
        assertEquals(0, new BigDecimal("100").compareTo(jdbc.queryForObject(
                "select quantity from stock_items where product_id = ? and warehouse_id = ?", BigDecimal.class, productId, warehouseId)));
        // The cashier can't approve their own prices.
        assertEquals(403, call(cashier, patch("/api/sales/" + id + "/approve-prices"), "{}").path("__status").asInt());

        JsonNode approved = call(admin, patch("/api/sales/" + id + "/approve-prices"), "{\"note\":\"Regular customer, bulk order\"}");
        assertEquals(200, approved.path("__status").asInt(), approved.toString());
        assertFalse(approved.at("/data/profit/needsApproval").asBoolean());
        assertEquals("Regular customer, bulk order", approved.at("/data/profit/approvalNote").asText());

        JsonNode done = call(cashier, patch("/api/sales/" + id + "/complete"), null);
        assertEquals(200, done.path("__status").asInt(), done.toString());
        assertEquals(0, new BigDecimal("2000").compareTo(done.at("/data/profit/profit").decimalValue()));
        assertEquals(0, new BigDecimal("10000").compareTo(jdbc.queryForObject(
                "select unit_cost from sale_lines where sale_id = ?", BigDecimal.class, id)));
        // Cost of goods sold in the books is the cost recorded on the line.
        assertEquals(0, new BigDecimal("20000").compareTo(jdbc.queryForObject(
                "select l.debit_amount from journal_entry_lines l join journal_entries e on e.id = l.journal_entry_id "
                        + "join accounts a on a.id = l.account_id where e.source_type = 'SALE' and e.source_id = ? and a.code = '5000'",
                BigDecimal.class, id)));
    }

    @Test
    void editingAnApprovedSale_needsANewApproval() throws Exception {
        long id = confirmedSale(cashier, "10500");
        assertEquals(200, call(admin, patch("/api/sales/" + id + "/approve-prices"), "{}").path("__status").asInt());
        JsonNode edited = call(cashier, put("/api/sales/" + id), sale("10400"));
        assertEquals(200, edited.path("__status").asInt(), edited.toString());
        assertTrue(edited.at("/data/profit/needsApproval").asBoolean());
        // The managers were told.
        assertTrue(jdbc.queryForObject("select count(*) from notifications where type = 'SALE_PRICE_APPROVAL' and link = ?",
                Integer.class, "/sales/" + id) > 0);
        assertEquals(200, call(cashier, patch("/api/sales/" + id + "/cancel"), null).path("__status").asInt());
    }

    @Test
    void aManagerCompletingTheSaleApprovesIt_andGoodPricesNeedNothing() throws Exception {
        long low = confirmedSale(admin, "10200");
        JsonNode done = call(admin, patch("/api/sales/" + low + "/complete"), null);
        assertEquals(200, done.path("__status").asInt(), done.toString());
        assertNotNull(done.at("/data/profit/approvedByName").textValue());

        long fine = confirmedSale(cashier, "12000");
        JsonNode ok = call(cashier, patch("/api/sales/" + fine + "/complete"), null);
        assertEquals(200, ok.path("__status").asInt(), ok.toString());
        assertTrue(ok.at("/data/profit/approvedByName").isNull());
        assertEquals(0, new BigDecimal("16.7").compareTo(ok.at("/data/profit/marginPercent").decimalValue()));
    }
}
