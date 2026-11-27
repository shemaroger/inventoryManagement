package com.company.tai.accounting;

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
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** A closed month still shows its revenue and profit; nothing new can be dated into it. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClosedMonthProfitLossIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();
    private static final String TS = String.valueOf(System.currentTimeMillis() / 1000);
    private String token;

    private JsonNode call(MockHttpServletRequestBuilder req, String body) throws Exception {
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) req.header("Authorization", "Bearer " + token);
        MvcResult r = mockMvc.perform(req).andReturn();
        String s = r.getResponse().getContentAsString();
        JsonNode node = mapper.readTree(s.isEmpty() ? "{}" : s);
        ((com.fasterxml.jackson.databind.node.ObjectNode) node).put("__status", r.getResponse().getStatus());
        return node;
    }

    @BeforeAll
    void setUp() throws Exception {
        String email = "pl-close-" + TS + "@example.com";
        long id = call(post("/api/auth/register"), "{\"fullName\":\"PL\",\"email\":\"" + email + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}").at("/data/userId").asLong();
        jdbc.update("delete from user_roles where user_id = ?", id);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where name = 'ADMIN'", id);
        JsonNode l = call(post("/api/auth/login"), "{\"email\":\"" + email + "\",\"password\":\"Password123!\"}");
        token = call(post("/api/auth/verify-otp"), "{\"challengeToken\":\"" + l.at("/data/challengeToken").asText() + "\",\"code\":\"" + l.at("/data/debugCode").asText() + "\"}")
                .at("/data/accessToken").asText();
    }

    @AfterAll
    void cleanup() {
        List<Long> ids = jdbc.queryForList("select id from journal_entries where description like ? or reference = 'Period close 2021-03-01 to 2021-03-31' "
                + "or reference = 'VAT return to 2022-02-28'", Long.class, "%-" + TS + "%");
        for (Long e : ids) {
            jdbc.update("delete from journal_entry_lines where journal_entry_id = ?", e);
            jdbc.update("delete from journal_entries where id = ?", e);
        }
    }

    private BigDecimal netProfit() throws Exception {
        JsonNode pl = call(get("/api/reports/profit-loss?startDate=2021-03-01&endDate=2021-03-31"), null);
        assertEquals(200, pl.path("__status").asInt(), pl.toString());
        return pl.at("/data/netIncome").decimalValue();
    }

    @Test
    void closedMonth_keepsItsProfit_andRefusesNewEntries() throws Exception {
        Long cash = jdbc.queryForObject("select id from accounts where code = '1000'", Long.class);
        Long sales = jdbc.queryForObject("select id from accounts where code = '4000'", Long.class);
        String entry = "{\"entryDate\":\"2021-03-%s\",\"description\":\"pl-close-" + TS + "\",\"lines\":[{\"accountId\":" + cash
                + ",\"debitAmount\":1000,\"creditAmount\":0},{\"accountId\":" + sales + ",\"debitAmount\":0,\"creditAmount\":1000}]}";
        assertEquals(200, call(post("/api/journal-entries"), entry.formatted("15")).path("__status").asInt());
        BigDecimal before = netProfit();
        assertTrue(before.compareTo(new BigDecimal("1000")) >= 0);

        assertEquals(200, call(post("/api/journal-entries/close-period?startDate=2021-03-01&endDate=2021-03-31"), null).path("__status").asInt());
        assertEquals(0, before.compareTo(netProfit()), "closing the month must not wipe its profit");

        assertEquals(409, call(post("/api/journal-entries"), entry.formatted("20")).path("__status").asInt());
    }

    // Paying February's VAT in March clears it, and doesn't reduce March's VAT figures.
    @Test
    void vatSettlement_clearsTheBalance_andIsLeftOutOfTheNextMonthsReport() throws Exception {
        long cash = jdbc.queryForObject("select id from accounts where code = '1000'", Long.class);
        long sales = jdbc.queryForObject("select id from accounts where code = '4000'", Long.class);
        long vatPayable = jdbc.queryForObject("select id from accounts where code = '2100'", Long.class);
        long inputVat = jdbc.queryForObject("select id from accounts where code = '1150'", Long.class);
        String sale = "{\"entryDate\":\"2022-02-10\",\"description\":\"vat-sale-" + TS + "\",\"lines\":[{\"accountId\":" + cash + ",\"debitAmount\":1180,\"creditAmount\":0},"
                + "{\"accountId\":" + sales + ",\"debitAmount\":0,\"creditAmount\":1000},{\"accountId\":" + vatPayable + ",\"debitAmount\":0,\"creditAmount\":180}]}";
        String purchase = "{\"entryDate\":\"2022-02-11\",\"description\":\"vat-buy-" + TS + "\",\"lines\":[{\"accountId\":" + inputVat + ",\"debitAmount\":50,\"creditAmount\":0},"
                + "{\"accountId\":" + cash + ",\"debitAmount\":0,\"creditAmount\":50}]}";
        assertEquals(200, call(post("/api/journal-entries"), sale).path("__status").asInt());
        assertEquals(200, call(post("/api/journal-entries"), purchase).path("__status").asInt());

        JsonNode feb = call(get("/api/reports/vat?startDate=2022-02-01&endDate=2022-02-28"), null).path("data");
        BigDecimal due = feb.path("balanceDue").decimalValue();
        assertEquals(0, new BigDecimal("180").compareTo(feb.path("outputVat").decimalValue()));
        assertEquals(0, new BigDecimal("50").compareTo(feb.path("inputVat").decimalValue()));
        assertTrue(feb.path("settledOn").isNull());

        String settle = "{\"startDate\":\"2022-02-01\",\"endDate\":\"2022-02-28\",\"paymentDate\":\"2022-03-15\",\"method\":\"BANK_TRANSFER\"}";
        JsonNode settled = call(post("/api/reports/vat/settle"), settle);
        assertEquals(200, settled.path("__status").asInt(), settled.toString());
        assertEquals("2022-03-15", settled.at("/data/settledOn").asText());
        assertEquals(0, due.compareTo(settled.at("/data/settledAmount").decimalValue()), "the whole balance due is settled");
        // After the payment, nothing is owed any more.
        JsonNode april = call(get("/api/reports/vat?startDate=2022-04-01&endDate=2022-04-30"), null).path("data");
        assertEquals(0, BigDecimal.ZERO.compareTo(april.path("balanceDue").decimalValue()));
        assertTrue(due.compareTo(BigDecimal.ZERO) > 0);
        // March: no VAT activity, so its report stays at zero despite the payment made in March.
        JsonNode mar = call(get("/api/reports/vat?startDate=2022-03-01&endDate=2022-03-31"), null).path("data");
        assertEquals(0, BigDecimal.ZERO.compareTo(mar.path("outputVat").decimalValue()));
        assertEquals(0, BigDecimal.ZERO.compareTo(mar.path("inputVat").decimalValue()));
        // Only once.
        assertEquals(409, call(post("/api/reports/vat/settle"), settle).path("__status").asInt());
    }

    // A statement's worth of lines ticked in one go, and unticked again.
    @Test
    void bankLines_canBeTickedInBulk() throws Exception {
        long cash = jdbc.queryForObject("select id from accounts where code = '1000'", Long.class);
        long bank = jdbc.queryForObject("select id from accounts where code = '1010'", Long.class);
        String entry = "{\"entryDate\":\"2022-05-%s\",\"description\":\"bulk-rec-" + TS + "\",\"lines\":[{\"accountId\":" + bank
                + ",\"debitAmount\":100,\"creditAmount\":0},{\"accountId\":" + cash + ",\"debitAmount\":0,\"creditAmount\":100}]}";
        call(post("/api/journal-entries"), entry.formatted("10"));
        call(post("/api/journal-entries"), entry.formatted("11"));
        List<Long> lines = jdbc.queryForList("select l.id from journal_entry_lines l join journal_entries e on e.id = l.journal_entry_id "
                + "where e.description = ? and l.account_id = ?", Long.class, "bulk-rec-" + TS, bank);
        assertEquals(2, lines.size());
        String ids = lines.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
        JsonNode r = call(post("/api/accounts/ledger-lines/reconcile"), "{\"lineIds\":[" + ids + "],\"reconciled\":true}");
        assertEquals(200, r.path("__status").asInt(), r.toString());
        assertEquals(2, r.path("data").asInt());
        assertEquals(2, jdbc.queryForObject("select count(*) from journal_entry_lines where id in (" + ids + ") and reconciled", Integer.class));
        call(post("/api/accounts/ledger-lines/reconcile"), "{\"lineIds\":[" + ids + "],\"reconciled\":false}");
        assertEquals(0, jdbc.queryForObject("select count(*) from journal_entry_lines where id in (" + ids + ") and reconciled", Integer.class));
        assertEquals(404, call(post("/api/accounts/ledger-lines/reconcile"), "{\"lineIds\":[999999999],\"reconciled\":true}").path("__status").asInt());
    }
}
