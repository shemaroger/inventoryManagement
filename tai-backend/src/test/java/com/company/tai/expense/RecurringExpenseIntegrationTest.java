package com.company.tai.expense;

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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Regular expenses: set up once, listed when due, recorded (amount adjustable) or skipped.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RecurringExpenseIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();

    private static final String TS = String.valueOf(System.currentTimeMillis() / 1000);
    private static final LocalDate TODAY = LocalDate.now();
    private static String adminToken;
    private static String staffToken;
    private static long fuelId;
    private static long rentCategoryId;
    private static Long dailyId;
    private static Long monthlyId;
    private static final List<Long> templateIds = new ArrayList<>();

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
        JsonNode v = call(post("/api/auth/verify-otp"), "{\"challengeToken\":\"" + l.at("/data/challengeToken").asText()
                + "\",\"code\":\"" + l.at("/data/debugCode").asText() + "\"}", null);
        return v.at("/data/accessToken").asText();
    }

    @BeforeAll
    void setUp() throws Exception {
        String admin = "rec-exp-admin-" + TS + "@example.com", staff = "rec-exp-staff-" + TS + "@example.com";
        long adminId = call(post("/api/auth/register"), "{\"fullName\":\"Rec Admin\",\"email\":\"" + admin + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}", null)
                .at("/data/userId").asLong();
        call(post("/api/auth/register"), "{\"fullName\":\"Rec Staff\",\"email\":\"" + staff + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}", null);
        assertFalse(adminId == 0, "admin registered");
        jdbc.update("delete from user_roles where user_id = ?", adminId);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where name = 'ADMIN'", adminId);
        adminToken = login(admin);
        staffToken = login(staff);
        fuelId = jdbc.queryForObject("select id from accounts where code = '5310'", Long.class);
        rentCategoryId = jdbc.queryForObject("select id from accounts where code = '5300'", Long.class);
    }

    @AfterAll
    void cleanup() {
        for (Long id : templateIds) {
            List<Long> entries = jdbc.queryForList("select journal_entry_id from expenses where recurring_expense_id = ?", Long.class, id);
            jdbc.update("delete from expenses where recurring_expense_id = ?", id);
            for (Long e : entries) {
                jdbc.update("delete from journal_entry_lines where journal_entry_id in (select id from journal_entries where reverses_entry_id = ? or id = ?)", e, e);
                jdbc.update("delete from journal_entries where reverses_entry_id = ?", e);
                jdbc.update("delete from journal_entries where id = ?", e);
            }
            jdbc.update("delete from recurring_expenses where id = ?", id);
        }
    }

    private static String template(String name, long categoryId, String amount, boolean variable, String frequency,
                                   String weekdays, LocalDate start) {
        return "{\"name\":\"" + name + "\",\"categoryId\":" + categoryId + ",\"amount\":" + amount + ",\"variableAmount\":" + variable
                + ",\"frequency\":\"" + frequency + "\"" + (weekdays != null ? ",\"weekdays\":" + weekdays : "")
                + ",\"startDate\":\"" + start + "\",\"paidMethod\":\"CASH\"}";
    }

    private List<LocalDate> dueDates(long templateId) throws Exception {
        JsonNode due = call(get("/api/recurring-expenses/due"), null, adminToken);
        List<LocalDate> dates = new ArrayList<>();
        due.path("data").forEach(d -> { if (d.path("recurringExpenseId").asLong() == templateId) dates.add(LocalDate.parse(d.path("dueDate").asText())); });
        return dates;
    }

    @Test
    @Order(1)
    void create_validatesAndDescribesTheSchedule() throws Exception {
        // Staff can't set them up; the end can't come before the start.
        assertEquals(403, status(call(post("/api/recurring-expenses"), template("x", fuelId, "1000", false, "DAILY", null, TODAY), staffToken)));
        String backwards = template("x", fuelId, "1000", false, "DAILY", null, TODAY).replace("}", ",\"endDate\":\"" + TODAY.minusDays(1) + "\"}");
        assertEquals(409, status(call(post("/api/recurring-expenses"), backwards, adminToken)));

        JsonNode daily = call(post("/api/recurring-expenses"),
                template("e2e casual wages " + TS, fuelId, "1000", false, "DAILY", "[1,2,3,4,5,6]", TODAY.minusDays(13)), adminToken);
        assertEquals(200, status(daily));
        dailyId = daily.at("/data/id").asLong();
        templateIds.add(dailyId);
        assertEquals("Every day except Sunday", daily.at("/data/schedule").asText());

        JsonNode monthly = call(post("/api/recurring-expenses"),
                template("e2e electricity " + TS, rentCategoryId, "20000", true, "MONTHLY", null, TODAY.minusMonths(1)), adminToken);
        assertEquals(200, status(monthly));
        monthlyId = monthly.at("/data/id").asLong();
        templateIds.add(monthlyId);
    }

    @Test
    @Order(2)
    void due_listsEveryUnpaidOccurrence_recordAdjusts_skipAndVoidWork() throws Exception {
        List<LocalDate> due = dueDates(dailyId);
        long expected = TODAY.minusDays(13).datesUntil(TODAY.plusDays(1)).filter(d -> d.getDayOfWeek() != DayOfWeek.SUNDAY).count();
        assertEquals(expected, due.size());
        assertTrue(due.stream().noneMatch(d -> d.getDayOfWeek() == DayOfWeek.SUNDAY));

        LocalDate first = due.get(0), second = due.get(1);
        // Recorded with an adjusted amount: becomes an expense for that day, leaves the list.
        JsonNode rec = call(post("/api/recurring-expenses/" + dailyId + "/record"), "{\"dueDate\":\"" + first + "\",\"amount\":1200}", adminToken);
        assertEquals(200, status(rec));
        assertEquals(0, new BigDecimal("1200").compareTo(rec.at("/data/amount").decimalValue()));
        assertEquals(first.toString(), rec.at("/data/expenseDate").asText());
        assertEquals(first.toString(), rec.at("/data/dueDate").asText());
        assertTrue(rec.at("/data/description").asText().startsWith("e2e casual wages"));
        assertFalse(dueDates(dailyId).contains(first));
        assertEquals(409, status(call(post("/api/recurring-expenses/" + dailyId + "/record"), "{\"dueDate\":\"" + first + "\"}", adminToken)));

        // A Sunday isn't on the schedule.
        LocalDate sunday = TODAY.with(java.time.temporal.TemporalAdjusters.previous(DayOfWeek.SUNDAY));
        assertEquals(409, status(call(post("/api/recurring-expenses/" + dailyId + "/record"), "{\"dueDate\":\"" + sunday + "\"}", adminToken)));

        // Skipped: leaves the list and can't be recorded; un-skipping brings it back.
        assertEquals(200, status(call(post("/api/recurring-expenses/" + dailyId + "/skip"), "{\"dueDate\":\"" + second + "\",\"reason\":\"No workers\"}", adminToken)));
        assertFalse(dueDates(dailyId).contains(second));
        assertEquals(409, status(call(post("/api/recurring-expenses/" + dailyId + "/record"), "{\"dueDate\":\"" + second + "\"}", adminToken)));
        assertEquals(200, status(call(delete("/api/recurring-expenses/" + dailyId + "/skip/" + second), null, adminToken)));
        assertTrue(dueDates(dailyId).contains(second));

        // Voiding the recorded one puts the day back on the list.
        assertEquals(200, status(call(post("/api/expenses/" + rec.at("/data/id").asLong() + "/void"), "{\"reason\":\"Wrong day\"}", adminToken)));
        assertTrue(dueDates(dailyId).contains(first));
    }

    @Test
    @Order(3)
    void variableAmount_suggestsTheLastAmountPaid() throws Exception {
        List<LocalDate> due = dueDates(monthlyId);
        assertFalse(due.isEmpty());
        JsonNode first = call(get("/api/recurring-expenses/due"), null, adminToken);
        assertTrue(first.path("data").toString().contains("20000"));
        assertEquals(200, status(call(post("/api/recurring-expenses/" + monthlyId + "/record"), "{\"dueDate\":\"" + due.get(0) + "\",\"amount\":23500}", adminToken)));
        JsonNode list = call(get("/api/recurring-expenses"), null, adminToken);
        JsonNode mine = null;
        for (JsonNode n : list.path("data")) if (n.path("id").asLong() == monthlyId) mine = n;
        assertNotNull(mine);
        assertEquals(0, new BigDecimal("23500").compareTo(mine.path("lastAmount").decimalValue()));
        // Recording without an amount uses the last one.
        if (due.size() > 1) {
            JsonNode next = call(post("/api/recurring-expenses/" + monthlyId + "/record"), "{\"dueDate\":\"" + due.get(1) + "\"}", adminToken);
            assertEquals(0, new BigDecimal("23500").compareTo(next.at("/data/amount").decimalValue()));
        }
        // Paused ones aren't listed and can't be recorded.
        String paused = template("e2e electricity " + TS, rentCategoryId, "20000", true, "MONTHLY", null, TODAY.minusMonths(1)).replace("}", ",\"active\":false}");
        assertEquals(200, status(call(put("/api/recurring-expenses/" + monthlyId), paused, adminToken)));
        assertTrue(dueDates(monthlyId).isEmpty());
    }
}
