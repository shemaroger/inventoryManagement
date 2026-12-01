package com.company.tai.reports;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.company.tai.reports.catalog.ReportCatalog;
import com.company.tai.reports.catalog.ReportDefinition;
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

/** Every report runs, with its defaults and with every filter it offers; targets can be set. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReportCatalogIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();
    private static final String TS = String.valueOf(System.currentTimeMillis() / 1000);
    private String admin;
    private String storekeeper;

    private JsonNode call(String token, MockHttpServletRequestBuilder req, String body) throws Exception {
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        req.header("Authorization", "Bearer " + token);
        MvcResult r = mockMvc.perform(req).andReturn();
        String s = r.getResponse().getContentAsString();
        JsonNode node = mapper.readTree(s.isEmpty() ? "{}" : s);
        ((com.fasterxml.jackson.databind.node.ObjectNode) node).put("__status", r.getResponse().getStatus());
        return node;
    }

    private String login(String role) throws Exception {
        String email = "reports-" + role.toLowerCase() + "-" + TS + "@example.com";
        MockHttpServletRequestBuilder reg = post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Reports " + role + "\",\"email\":\"" + email + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}");
        long id = mapper.readTree(mockMvc.perform(reg).andReturn().getResponse().getContentAsString()).at("/data/userId").asLong();
        jdbc.update("delete from user_roles where user_id = ?", id);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where name = ?", id, role);
        JsonNode l = mapper.readTree(mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"Password123!\"}")).andReturn().getResponse().getContentAsString());
        return mapper.readTree(mockMvc.perform(post("/api/auth/verify-otp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challengeToken\":\"" + l.at("/data/challengeToken").asText() + "\",\"code\":\"" + l.at("/data/debugCode").asText() + "\"}"))
                .andReturn().getResponse().getContentAsString()).at("/data/accessToken").asText();
    }

    @BeforeAll
    void setUp() throws Exception {
        admin = login("ADMIN");
        storekeeper = login("STOREKEEPER");
    }

    private Long first(String sql) {
        List<Long> ids = jdbc.queryForList(sql, Long.class);
        return ids.isEmpty() ? null : ids.get(0);
    }

    @Test
    void everyReportRuns_withDefaults_andWithAllItsFilters() throws Exception {
        LocalDate today = LocalDate.now();
        String[] values = {
                "warehouseId=" + first("select id from warehouses order by id"), "branchId=" + first("select id from branches order by id"),
                "customerId=" + first("select customer_id from sales order by id"), "sellerId=" + first("select created_by from sales where created_by is not null order by id"),
                "productId=" + first("select product_id from sale_lines order by id"), "categoryId=" + first("select id from categories order by id"),
                "supplierId=" + first("select id from suppliers order by id"), "method=CASH", "accountId=" + first("select id from payment_accounts order by id"),
                "paymentType=CREDIT", "movementType=INCREASE", "groupBy=week", "source=CASH_SALE", "year=" + today.getYear(), "onlyLow=true", "status=OPEN"};
        List<String> failures = new ArrayList<>();
        for (ReportDefinition def : ReportCatalog.ALL) {
            JsonNode plain = call(admin, get("/api/reports/catalog/" + def.key()), null);
            if (plain.path("__status").asInt() != 200) failures.add(def.key() + " (defaults): " + plain.path("message").asText());
            else assertTrue(plain.at("/data/columns").size() > 0, def.key());

            StringBuilder q = new StringBuilder("from=" + today.minusYears(2) + "&to=" + today);
            for (String v : values) {
                String name = v.substring(0, v.indexOf('='));
                String filter = switch (name) {
                    case "warehouseId" -> "warehouse"; case "branchId" -> "branch"; case "customerId" -> "customer"; case "sellerId" -> "seller";
                    case "productId" -> "product"; case "categoryId" -> "category"; case "supplierId" -> "supplier"; case "accountId" -> "account";
                    default -> name;
                };
                if (def.filters().contains(filter) && !v.endsWith("=null")) q.append('&').append(v);
            }
            JsonNode filtered = call(admin, get("/api/reports/catalog/" + def.key() + "?" + q), null);
            if (filtered.path("__status").asInt() != 200) failures.add(def.key() + " (" + q + "): " + filtered.path("message").asText());
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
        assertEquals(200, call(admin, get("/api/reports/catalog/options"), null).path("__status").asInt());
    }

    @Test
    void totalsAddUp_andMoneyReportsNeedFinancialAccess() throws Exception {
        JsonNode r = call(admin, get("/api/reports/catalog/sales-history?from=2000-01-01&to=" + LocalDate.now()), null).path("data");
        BigDecimal sum = BigDecimal.ZERO;
        for (JsonNode row : r.path("rows")) sum = sum.add(row.path("total").decimalValue());
        assertEquals(0, sum.compareTo(r.at("/totals/total").decimalValue()));
        // Cards with the previous period of the same length; summary lines lead to their detail.
        JsonNode day = call(admin, get("/api/reports/catalog/sales-by-day?from=2026-03-01&to=2026-03-31"), null).path("data");
        assertEquals("2026-02-01", day.path("previousFrom").asText(), "March is compared with February");
        assertEquals("2026-02-28", day.path("previousTo").asText());
        assertEquals("total", day.at("/highlights/1/key").asText());
        assertTrue(day.at("/highlights/1/previous").isNumber());
        for (JsonNode row : day.path("rows")) {
            String date = row.path("date").asText();
            if (row.path("sales").asInt() > 0) {
                assertEquals("/reports/r/sales-history?preset=CUSTOM&from=" + date + "&to=" + date, row.path("_link").asText());
            } else {
                assertTrue(row.path("_link").isMissingNode(), "an empty day leads nowhere: " + date);
            }
        }
        JsonNode debtors = call(admin, get("/api/reports/catalog/debtors"), null).path("data");
        assertTrue(debtors.at("/highlights/0/previous").isNull(), "a picture of now has nothing to compare with");
        for (JsonNode row : debtors.path("rows")) assertTrue(row.path("_link").asText().startsWith("/reports/r/credit-sales?"), row.toString());
        // The catalogue only lists what the user may open; a storekeeper sees no reports at all.
        assertEquals(403, call(storekeeper, get("/api/reports/catalog"), null).path("__status").asInt());
        assertEquals(404, call(admin, get("/api/reports/catalog/no-such-report"), null).path("__status").asInt());
        assertEquals(409, call(admin, get("/api/reports/catalog/sales-history?from=2026-02-01&to=2026-01-01"), null).path("__status").asInt());
    }

    @Test
    void targetsCanBeSet_andShowAgainstActualSales() throws Exception {
        int year = 2031;
        JsonNode saved = call(admin, put("/api/sales-targets"), "{\"year\":" + year + ",\"userId\":null,\"amounts\":{\"1\":1000000,\"2\":1200000}}");
        assertEquals(200, saved.path("__status").asInt(), saved.toString());
        assertEquals(2, saved.path("data").size());
        JsonNode rep = call(admin, get("/api/reports/catalog/sales-targets?year=" + year), null).path("data");
        assertEquals(12, rep.path("rows").size());
        assertEquals(0, new BigDecimal("1000000").compareTo(rep.at("/rows/0/target").decimalValue()));
        assertEquals(0, new BigDecimal("2200000").compareTo(rep.at("/totals/target").decimalValue()));
        // Saving again replaces that year's targets.
        call(admin, put("/api/sales-targets"), "{\"year\":" + year + ",\"userId\":null,\"amounts\":{\"3\":500000}}");
        assertEquals(1, call(admin, get("/api/sales-targets?year=" + year), null).path("data").size());
        assertEquals(403, call(storekeeper, put("/api/sales-targets"), "{\"year\":" + year + ",\"amounts\":{}}").path("__status").asInt());
        jdbc.update("delete from sales_targets where extract(year from month) = ?", year);
    }
}
