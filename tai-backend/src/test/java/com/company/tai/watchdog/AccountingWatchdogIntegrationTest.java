package com.company.tai.watchdog;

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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * The watchdog finds real problems, alerts once, keeps one alert per problem, lets warnings be
 * dismissed (not critical ones) and resolves alerts by itself once the problem is fixed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AccountingWatchdogIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();

    private static final String TS = String.valueOf(System.currentTimeMillis() / 1000);
    private static String adminToken;
    private static String staffToken;
    private static long adminId;
    private static final List<Long> expenseIds = new ArrayList<>();
    private static Long injectedLineId;

    private JsonNode call(MockHttpServletRequestBuilder req, String body, String token) throws Exception {
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) req.header("Authorization", "Bearer " + token);
        MvcResult r = mockMvc.perform(req).andReturn();
        String s = r.getResponse().getContentAsString();
        JsonNode node = mapper.readTree(s.isEmpty() ? "{}" : s);
        ((com.fasterxml.jackson.databind.node.ObjectNode) node).put("__status", r.getResponse().getStatus());
        return node;
    }

    private static int status(JsonNode n) {
        return n.path("__status").asInt();
    }

    private String login(String email) throws Exception {
        JsonNode l = call(post("/api/auth/login"), "{\"email\":\"" + email + "\",\"password\":\"Password123!\"}", null);
        return call(post("/api/auth/verify-otp"), "{\"challengeToken\":\"" + l.at("/data/challengeToken").asText()
                + "\",\"code\":\"" + l.at("/data/debugCode").asText() + "\"}", null).at("/data/accessToken").asText();
    }

    @BeforeAll
    void setUp() throws Exception {
        String admin = "wd-admin-" + TS + "@example.com", staff = "wd-staff-" + TS + "@example.com";
        adminId = call(post("/api/auth/register"), "{\"fullName\":\"WD Admin\",\"email\":\"" + admin
                + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}", null).at("/data/userId").asLong();
        call(post("/api/auth/register"), "{\"fullName\":\"WD Staff\",\"email\":\"" + staff + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}", null);
        jdbc.update("delete from user_roles where user_id = ?", adminId);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where name = 'ADMIN'", adminId);
        adminToken = login(admin);
        staffToken = login(staff);
    }

    @AfterAll
    void cleanup() {
        if (injectedLineId != null) jdbc.update("delete from journal_entry_lines where id = ?", injectedLineId);
        for (Long id : expenseIds) {
            Long entry = jdbc.queryForObject("select journal_entry_id from expenses where id = ?", Long.class, id);
            jdbc.update("delete from expenses where id = ?", id);
            jdbc.update("delete from journal_entry_lines where journal_entry_id in (select id from journal_entries where id = ? or reverses_entry_id = ?)", entry, entry);
            jdbc.update("delete from journal_entries where reverses_entry_id = ?", entry);
            jdbc.update("delete from journal_entries where id = ?", entry);
        }
        jdbc.update("delete from accounting_alerts where details like ?", "%wd-" + TS + "%");
        jdbc.update("delete from accounting_alerts where alert_key like 'UNBALANCED_ENTRY:%' or alert_key like 'EXPENSE_NOT_POSTED:%' or alert_key = 'TRIAL_BALANCE'");
    }

    private JsonNode run() throws Exception {
        JsonNode r = call(post("/api/accounting-health/run"), null, adminToken);
        assertEquals(200, status(r));
        return r.path("data");
    }

    private JsonNode openAlert(String checkCode, String contains) throws Exception {
        for (JsonNode a : call(get("/api/accounting-health/alerts"), null, adminToken).path("data")) {
            if (a.path("checkCode").asText().equals(checkCode) && a.toString().contains(contains)) return a;
        }
        return null;
    }

    private long expense(String payee) throws Exception {
        Long fuel = jdbc.queryForObject("select id from accounts where code = '5330'", Long.class);
        JsonNode e = call(post("/api/expenses"), "{\"expenseDate\":\"" + LocalDate.now() + "\",\"categoryId\":" + fuel
                + ",\"description\":\"fuel\",\"payee\":\"" + payee + "\",\"amount\":4321,\"paidMethod\":\"CASH\"}", adminToken);
        assertEquals(200, status(e));
        long id = e.at("/data/id").asLong();
        expenseIds.add(id);
        return id;
    }

    @Test
    @Order(1)
    void everyCheckRuns_andOnlyAccountingPeopleSeeIt() throws Exception {
        assertEquals(403, status(call(get("/api/accounting-health/summary"), null, staffToken)));
        assertEquals(403, status(call(post("/api/accounting-health/run"), null, staffToken)));
        JsonNode summary = run();
        assertNotNull(summary.path("lastRunAt").asText(null));
        for (JsonNode c : summary.path("checks")) {
            assertNotEquals("ERROR", c.path("status").asText(), c.path("code").asText() + " failed: " + c.path("error").asText());
            assertNotEquals("NOT_RUN", c.path("status").asText(), c.path("code").asText());
        }
        assertEquals(17, summary.path("checks").size());
    }

    @Test
    @Order(2)
    void duplicateExpense_alerts_notifies_canBeDismissed_andResolvesWhenFixed() throws Exception {
        String payee = "wd-" + TS;
        expense(payee);
        long second = expense(payee);
        run();
        JsonNode alert = openAlert("DUPLICATE_EXPENSE", payee);
        assertNotNull(alert, "duplicate expenses should raise an alert");
        assertEquals("WARNING", alert.path("severity").asText());
        Integer notified = jdbc.queryForObject("select count(*) from notifications where user_id = ? and type = 'ACCOUNTING_ALERT'", Integer.class, adminId);
        assertTrue(notified >= 1, "accounting people are notified");

        // Found again: the same alert, not a second one, and no second notification for it.
        run();
        JsonNode again = openAlert("DUPLICATE_EXPENSE", payee);
        assertEquals(alert.path("id").asLong(), again.path("id").asLong());
        assertEquals(2, again.path("timesDetected").asInt());

        // Dismissed: no longer open, still tracked.
        assertEquals(403, status(call(post("/api/accounting-health/alerts/" + alert.path("id").asLong() + "/dismiss"), "{\"reason\":\"x\"}", staffToken)));
        assertEquals(200, status(call(post("/api/accounting-health/alerts/" + alert.path("id").asLong() + "/dismiss"), "{\"reason\":\"Two trucks filled\"}", adminToken)));
        run();
        assertNull(openAlert("DUPLICATE_EXPENSE", payee));
        assertEquals("DISMISSED", jdbc.queryForObject("select status from accounting_alerts where id = ?", String.class, alert.path("id").asLong()));

        // Fixed (one voided): resolved by itself.
        call(post("/api/expenses/" + second + "/void"), "{\"reason\":\"Entered twice\"}", adminToken);
        run();
        assertEquals("RESOLVED", jdbc.queryForObject("select status from accounting_alerts where id = ?", String.class, alert.path("id").asLong()));
    }

    @Test
    @Order(3)
    void criticalProblems_cantBeDismissed_andResolveOnceFixed() throws Exception {
        // An expense whose entry doesn't match its amount.
        long id = expense("wd-" + TS + "-b");
        jdbc.update("update expenses set amount = amount + 100 where id = ?", id);
        // And a journal line that unbalances an entry.
        Long entry = jdbc.queryForObject("select journal_entry_id from expenses where id = ?", Long.class, id);
        Long cash = jdbc.queryForObject("select id from accounts where code = '1000'", Long.class);
        injectedLineId = jdbc.queryForObject("insert into journal_entry_lines (journal_entry_id, account_id, debit_amount, credit_amount) values (?, ?, 5, 0) returning id",
                Long.class, entry, cash);
        run();
        JsonNode expenseAlert = openAlert("EXPENSE_NOT_POSTED", jdbc.queryForObject("select expense_number from expenses where id = ?", String.class, id));
        assertNotNull(expenseAlert);
        assertEquals("CRITICAL", expenseAlert.path("severity").asText());
        assertNotNull(openAlert("UNBALANCED_ENTRY", "#" + entry));
        assertNotNull(openAlert("TRIAL_BALANCE", ""));
        assertEquals(409, status(call(post("/api/accounting-health/alerts/" + expenseAlert.path("id").asLong() + "/dismiss"), "{\"reason\":\"x\"}", adminToken)));
        JsonNode summary = call(get("/api/accounting-health/summary"), null, adminToken).path("data");
        assertTrue(summary.path("critical").asInt() >= 3);

        jdbc.update("delete from journal_entry_lines where id = ?", injectedLineId);
        injectedLineId = null;
        jdbc.update("update expenses set amount = amount - 100 where id = ?", id);
        run();
        assertNull(openAlert("EXPENSE_NOT_POSTED", jdbc.queryForObject("select expense_number from expenses where id = ?", String.class, id)));
        assertNull(openAlert("UNBALANCED_ENTRY", "#" + entry));
        assertNull(openAlert("TRIAL_BALANCE", ""));
    }
}
