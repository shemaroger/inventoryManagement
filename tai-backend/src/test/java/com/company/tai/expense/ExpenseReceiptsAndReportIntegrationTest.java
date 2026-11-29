package com.company.tai.expense;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Receipts attached to expenses, and the expense report (the Transport + Fuel + Loading example). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ExpenseReceiptsAndReportIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();
    private static final String TS = String.valueOf(System.currentTimeMillis() / 1000);
    private String token;
    private long userId;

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
        String email = "exp-receipts-" + TS + "@example.com";
        userId = call(post("/api/auth/register"), "{\"fullName\":\"Receipts Tester\",\"email\":\"" + email
                + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}").at("/data/userId").asLong();
        jdbc.update("delete from user_roles where user_id = ?", userId);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where name = 'ACCOUNTANT'", userId);
        JsonNode l = call(post("/api/auth/login"), "{\"email\":\"" + email + "\",\"password\":\"Password123!\"}");
        token = call(post("/api/auth/verify-otp"), "{\"challengeToken\":\"" + l.at("/data/challengeToken").asText() + "\",\"code\":\""
                + l.at("/data/debugCode").asText() + "\"}").at("/data/accessToken").asText();
    }

    private long category(String code) {
        return jdbc.queryForObject("select id from accounts where code = ?", Long.class, code);
    }

    private long record(String code, String description, int amount, String method) throws Exception {
        return record("2023-06-15", code, description, amount, method);
    }

    private long record(String date, String code, String description, int amount, String method) throws Exception {
        JsonNode r = call(post("/api/expenses"), "{\"expenseDate\":\"" + date + "\",\"categoryId\":" + category(code)
                + ",\"description\":\"" + description + " " + TS + "\",\"amount\":" + amount + ",\"paidMethod\":\"" + method + "\"}");
        assertEquals(200, r.path("__status").asInt(), r.toString());
        return r.at("/data/id").asLong();
    }

    @Test
    void reportTotalsByCategory_likeTheExample() throws Exception {
        record("5330", "Transport", 30000, "CASH");
        record("5335", "Fuel", 50000, "CASH");
        record("5345", "Loading", 15000, "BANK_TRANSFER");
        long voided = record("5335", "Fuel twice by mistake", 50000, "CASH");
        call(post("/api/expenses/" + voided + "/void"), "{\"reason\":\"duplicate\"}");

        JsonNode rep = call(get("/api/expenses/report?from=2023-06-01&to=2023-06-30&recordedById=" + userId), null);
        assertEquals(200, rep.path("__status").asInt(), rep.toString());
        JsonNode d = rep.path("data");
        assertEquals(3, d.path("count").asInt(), "voided expenses are left out");
        assertEquals(0, new BigDecimal("95000").compareTo(d.path("paid").decimalValue()));
        assertEquals("Fuel", d.at("/byCategory/0/label").asText(), "biggest category first");
        assertEquals(0, new BigDecimal("50000").compareTo(d.at("/byCategory/0/paid").decimalValue()));
        assertEquals(3, d.path("byCategory").size());
        assertEquals(2, d.path("byMethod").size());
        assertEquals("Receipts Tester", d.at("/byRecorder/0/label").asText());
        assertEquals(3, d.path("expenses").size());

        // Filtering the list by who recorded it.
        JsonNode list = call(get("/api/expenses?from=2023-06-01&to=2023-06-30&recordedById=" + userId), null);
        assertEquals(4, list.at("/data/content").size());
        JsonNode recorders = call(get("/api/expenses/recorders"), null);
        assertTrue(recorders.path("data").toString().contains("Receipts Tester"), recorders.toString());
    }

    // The dropdown offers what was recorded before (with how it was paid) and common expenses.
    @Test
    void suggestionsOfferPastAndCommonExpenses() throws Exception {
        long id = record(java.time.LocalDate.now().toString(), "5345", "Offloading cement truck", 15000, "CASH");
        assertTrue(id > 0);
        JsonNode s = call(get("/api/expenses/suggestions"), null);
        assertEquals(200, s.path("__status").asInt(), s.toString());
        JsonNode mine = null, common = null;
        for (JsonNode item : s.at("/data/items")) {
            if (item.path("description").asText().equals("Offloading cement truck " + TS)) mine = item;
            if (item.path("description").asText().equals("Fuel — generator")) common = item;
        }
        assertNotNull(mine, "a recorded expense is offered again");
        assertEquals("Loading and offloading", mine.path("categoryName").asText());
        assertEquals(0, new BigDecimal("15000").compareTo(mine.path("lastAmount").decimalValue()));
        assertEquals("CASH", mine.path("lastMethod").asText());
        assertNotNull(common, "common expenses are offered too");
        assertEquals(0, common.path("timesUsed").asInt());
        assertEquals("Fuel", common.path("categoryName").asText());
    }

    @Test
    void receiptsCanBeAttachedViewedAndRemoved() throws Exception {
        long id = record("5370", "Bank charges", 12000, "BANK_TRANSFER");
        byte[] photo = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        MvcResult up = mockMvc.perform(multipart("/api/expenses/" + id + "/attachments")
                        .file(new MockMultipartFile("files", "C:\\phone\\receipt.png", "image/png", photo))
                        .file(new MockMultipartFile("files", "statement.pdf", "application/pdf", "%PDF-1.4".getBytes()))
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertEquals(200, up.getResponse().getStatus(), up.getResponse().getContentAsString());
        JsonNode saved = mapper.readTree(up.getResponse().getContentAsString()).path("data");
        assertEquals("receipt.png", saved.at("/0/fileName").asText(), "only the file's own name is kept");
        long photoId = saved.at("/0/id").asLong();

        assertEquals(2, call(get("/api/expenses/" + id), null).at("/data/receiptCount").asInt());
        MvcResult file = mockMvc.perform(get("/api/expenses/" + id + "/attachments/" + photoId).header("Authorization", "Bearer " + token)).andReturn();
        assertEquals(200, file.getResponse().getStatus());
        assertEquals("image/png", file.getResponse().getContentType());
        assertTrue(Arrays.equals(photo, file.getResponse().getContentAsByteArray()));

        // Not a photo or PDF.
        MvcResult bad = mockMvc.perform(multipart("/api/expenses/" + id + "/attachments")
                        .file(new MockMultipartFile("files", "run.html", "text/html", "<script>".getBytes()))
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertEquals(409, bad.getResponse().getStatus());

        assertEquals(200, call(delete("/api/expenses/" + id + "/attachments/" + photoId), null).path("__status").asInt());
        assertEquals(1, call(get("/api/expenses/" + id + "/attachments"), null).path("data").size());
        // A receipt can't be read through another expense.
        assertEquals(404, call(get("/api/expenses/" + (id + 100000) + "/attachments/" + saved.at("/1/id").asLong()), null).path("__status").asInt());

        // A voided expense keeps its receipts as they were.
        call(post("/api/expenses/" + id + "/void"), "{\"reason\":\"test\"}");
        assertEquals(409, call(delete("/api/expenses/" + id + "/attachments/" + saved.at("/1/id").asLong()), null).path("__status").asInt());
    }
}
