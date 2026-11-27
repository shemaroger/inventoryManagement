package com.company.tai.asset;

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
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Fixed assets: bought or already owned, depreciated monthly, sold or written off, voided —
 * each posting the matching journal entry.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FixedAssetIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();

    private static final String TS = String.valueOf(System.currentTimeMillis() / 1000);
    private static final LocalDate TODAY = LocalDate.now();
    private static final YearMonth LAST_MONTH = YearMonth.now().minusMonths(1);
    private static String adminToken;
    private static String staffToken;
    private static Long computerId;
    private static Long vehicleId;
    private static final List<Long> assetIds = new ArrayList<>();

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
        String admin = "fa-admin-" + TS + "@example.com", staff = "fa-staff-" + TS + "@example.com";
        long adminId = call(post("/api/auth/register"), "{\"fullName\":\"FA Admin\",\"email\":\"" + admin
                + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}", null).at("/data/userId").asLong();
        call(post("/api/auth/register"), "{\"fullName\":\"FA Staff\",\"email\":\"" + staff + "\",\"password\":\"Password123!\",\"roleName\":\"STAFF\"}", null);
        jdbc.update("delete from user_roles where user_id = ?", adminId);
        jdbc.update("insert into user_roles (user_id, role_id) select ?, id from roles where name = 'ADMIN'", adminId);
        adminToken = login(admin);
        staffToken = login(staff);
    }

    @AfterAll
    void cleanup() {
        for (Long id : assetIds) {
            List<Long> entries = new ArrayList<>(jdbc.queryForList(
                    "select journal_entry_id from fixed_asset_depreciation where asset_id = ? and journal_entry_id is not null", Long.class, id));
            // Purchase and disposal entries (including replaced and reversed ones) point back to the asset.
            entries.addAll(jdbc.queryForList("select id from journal_entries where source_type = 'ASSET' and source_id = ?", Long.class, id));
            jdbc.update("delete from fixed_asset_depreciation where asset_id = ?", id);
            jdbc.update("delete from fixed_assets where id = ?", id);
            for (Long e : entries.stream().distinct().toList()) {
                jdbc.update("delete from journal_entry_lines where journal_entry_id in (select id from journal_entries where reverses_entry_id = ? or id = ?)", e, e);
                jdbc.update("delete from journal_entries where reverses_entry_id = ?", e);
                jdbc.update("delete from journal_entries where id = ?", e);
            }
        }
    }

    private BigDecimal net(long entryId, String code) {
        return jdbc.queryForObject("select coalesce(sum(l.debit_amount - l.credit_amount), 0) from journal_entry_lines l "
                + "join accounts a on a.id = l.account_id where l.journal_entry_id = ? and a.code = ?", BigDecimal.class, entryId, code);
    }

    private static void assertMoney(String expected, JsonNode actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual.decimalValue()), "expected " + expected + " but was " + actual);
    }

    @Test
    @Order(1)
    void register_bought_andAlreadyOwned() throws Exception {
        String computer = "{\"name\":\"e2e laptop " + TS + "\",\"category\":\"COMPUTERS\",\"acquisitionDate\":\"" + TODAY.minusMonths(3)
                + "\",\"amountPaid\":1180000,\"vatAmount\":180000,\"funding\":\"PAID\",\"paidMethod\":\"CASH\"}";
        assertEquals(403, status(call(post("/api/fixed-assets"), computer, staffToken)));
        JsonNode c = call(post("/api/fixed-assets"), computer, adminToken);
        assertEquals(200, status(c));
        computerId = c.at("/data/id").asLong();
        assetIds.add(computerId);
        assertTrue(c.at("/data/assetNumber").asText().startsWith("FA-"));
        assertEquals(24, c.at("/data/usefulLifeMonths").asInt()); // the category's usual life
        assertMoney("1000000", c.at("/data/cost"));
        assertMoney("41666.67", c.at("/data/monthlyDepreciation"));
        long entry = c.at("/data/acquisitionEntryId").asLong();
        assertEquals(0, new BigDecimal("1000000").compareTo(net(entry, "1500")));
        assertEquals(0, new BigDecimal("180000").compareTo(net(entry, "1150")));
        assertEquals(0, new BigDecimal("-1180000").compareTo(net(entry, "1000")));

        // A vehicle owned for 24 months before being registered: what it lost so far is taken as
        // already depreciated, and the rest is spread over the remaining life.
        LocalDate bought = TODAY.minusMonths(24);
        JsonNode v = call(post("/api/fixed-assets"), "{\"name\":\"e2e truck " + TS + "\",\"category\":\"VEHICLES\",\"acquisitionDate\":\""
                + bought + "\",\"amountPaid\":4800000,\"funding\":\"EXISTING\"}", adminToken);
        assertEquals(200, status(v));
        vehicleId = v.at("/data/id").asLong();
        assetIds.add(vehicleId);
        long elapsed = ChronoUnit.MONTHS.between(YearMonth.from(bought).plusMonths(1), YearMonth.now());
        BigDecimal opening = new BigDecimal("100000").multiply(BigDecimal.valueOf(elapsed));
        assertMoney(opening.toPlainString(), v.at("/data/accumulatedDepreciation"));
        assertMoney("100000", v.at("/data/monthlyDepreciation"));
        long vEntry = v.at("/data/acquisitionEntryId").asLong();
        assertEquals(0, new BigDecimal("4800000").compareTo(net(vEntry, "1500")));
        assertEquals(0, opening.negate().compareTo(net(vEntry, "1510")));
        assertEquals(0, new BigDecimal("4800000").subtract(opening).negate().compareTo(net(vEntry, "3000")));

        // Land isn't depreciated; VAT can't be reclaimed on something already owned.
        JsonNode land = call(post("/api/fixed-assets"), "{\"name\":\"e2e plot " + TS + "\",\"category\":\"LAND\",\"acquisitionDate\":\""
                + TODAY + "\",\"amountPaid\":10000000,\"funding\":\"EXISTING\"}", adminToken);
        assertEquals(200, status(land));
        assetIds.add(land.at("/data/id").asLong());
        assertMoney("0", land.at("/data/monthlyDepreciation"));
        assertTrue(land.at("/data/depreciationFrom").isNull());
        assertEquals(409, status(call(post("/api/fixed-assets"), "{\"name\":\"x\",\"category\":\"OTHER\",\"acquisitionDate\":\"" + TODAY
                + "\",\"amountPaid\":1000,\"vatAmount\":100,\"funding\":\"EXISTING\"}", adminToken)));
    }

    @Test
    @Order(2)
    void depreciation_postsLastMonth_onceOnly() throws Exception {
        JsonNode preview = call(get("/api/fixed-assets/depreciation/preview"), null, adminToken);
        assertEquals(200, status(preview));
        // Bought 3 months ago: charged from the month after, so two months are due by the end of last month.
        long months = ChronoUnit.MONTHS.between(YearMonth.from(TODAY.minusMonths(3)).plusMonths(1), LAST_MONTH) + 1;
        BigDecimal expected = new BigDecimal("41666.67").multiply(BigDecimal.valueOf(months));
        JsonNode line = null;
        for (JsonNode l : preview.at("/data/lines")) if (l.path("assetId").asLong() == computerId) line = l;
        assertNotNull(line);
        assertMoney(expected.toPlainString(), line.path("amount"));
        assertTrue(preview.at("/data/lines").toString().indexOf("\"assetId\":" + vehicleId) < 0, "the truck starts next month");

        assertEquals(403, status(call(post("/api/fixed-assets/depreciation/run"), null, staffToken)));
        assertEquals(409, status(call(post("/api/fixed-assets/depreciation/run?month=" + YearMonth.now()), null, adminToken)));
        JsonNode run = call(post("/api/fixed-assets/depreciation/run"), null, adminToken);
        assertEquals(200, status(run));
        long entry = run.at("/data/journalEntryId").asLong();
        assertEquals(0, run.at("/data/total").decimalValue().compareTo(net(entry, "5500")));
        assertEquals(0, run.at("/data/total").decimalValue().negate().compareTo(net(entry, "1510")));
        assertEquals(409, status(call(post("/api/fixed-assets/depreciation/run"), null, adminToken)));

        JsonNode detail = call(get("/api/fixed-assets/" + computerId), null, adminToken);
        assertMoney(expected.toPlainString(), detail.at("/data/accumulatedDepreciation"));
        assertTrue(detail.at("/data/schedule/0/posted").asBoolean());
        assertEquals(entry, jdbc.queryForObject("select journal_entry_id from fixed_asset_depreciation where asset_id = ? limit 1", Long.class, computerId));
        // Depreciation can't be undone from the journal.
        assertEquals(409, status(call(post("/api/journal-entries/" + entry + "/reverse"), "{\"reason\":\"x\"}", adminToken)));
    }

    @Test
    @Order(3)
    void dispose_sold_postsTheLoss_andVoid_onlyBeforeDepreciation() throws Exception {
        // Voiding isn't allowed once depreciation has been charged.
        assertEquals(409, status(call(post("/api/fixed-assets/" + computerId + "/void"), "{\"reason\":\"oops\"}", adminToken)));

        JsonNode before = call(get("/api/fixed-assets/" + computerId), null, adminToken);
        BigDecimal bookValue = before.at("/data/bookValue").decimalValue();
        JsonNode sold = call(post("/api/fixed-assets/" + computerId + "/dispose"),
                "{\"disposalDate\":\"" + TODAY + "\",\"proceeds\":900000,\"method\":\"CASH\",\"reason\":\"Sold to staff\"}", adminToken);
        assertEquals(200, status(sold));
        assertEquals("DISPOSED", sold.at("/data/status").asText());
        BigDecimal gain = new BigDecimal("900000").subtract(bookValue);
        assertMoney(gain.toPlainString(), sold.at("/data/gainOrLoss"));
        long entry = sold.at("/data/disposalEntryId").asLong();
        assertEquals(0, new BigDecimal("-1000000").compareTo(net(entry, "1500")));
        assertEquals(0, new BigDecimal("900000").compareTo(net(entry, "1000")));
        assertEquals(0, gain.negate().compareTo(net(entry, gain.signum() < 0 ? "5510" : "4900")));
        assertEquals(409, status(call(post("/api/fixed-assets/" + computerId + "/dispose"),
                "{\"disposalDate\":\"" + TODAY + "\",\"proceeds\":0,\"reason\":\"again\"}", adminToken)));

        // The truck has no depreciation charged yet: it can be voided, which reverses its entry.
        JsonNode voided = call(post("/api/fixed-assets/" + vehicleId + "/void"), "{\"reason\":\"Registered twice\"}", adminToken);
        assertEquals(200, status(voided));
        assertEquals("VOIDED", voided.at("/data/status").asText());
        long vEntry = voided.at("/data/acquisitionEntryId").asLong();
        assertEquals(0, BigDecimal.ZERO.compareTo(jdbc.queryForObject(
                "select coalesce(sum(l.debit_amount - l.credit_amount), 0) from journal_entry_lines l join journal_entries e on e.id = l.journal_entry_id "
                        + "join accounts a on a.id = l.account_id where (e.id = ? or e.reverses_entry_id = ?) and a.code = '1500'", BigDecimal.class, vEntry, vEntry)));

        JsonNode summary = call(get("/api/fixed-assets/summary"), null, adminToken);
        assertEquals(200, status(summary));
    }

    @Test
    @Order(4)
    void edit_fullyBeforeDepreciation_estimatesOnlyAfter_andReinstate() throws Exception {
        // A fresh asset: every value can be corrected; the purchase entry is reversed and posted again.
        String chair = "{\"name\":\"e2e chairs " + TS + "\",\"category\":\"FURNITURE\",\"acquisitionDate\":\"" + TODAY
                + "\",\"amountPaid\":%s,\"funding\":\"PAID\",\"paidMethod\":\"%s\",\"location\":\"%s\"}";
        JsonNode created = call(post("/api/fixed-assets"), chair.formatted("480000", "CASH", "Office"), adminToken);
        long chairId = created.at("/data/id").asLong();
        assetIds.add(chairId);
        long firstEntry = created.at("/data/acquisitionEntryId").asLong();
        JsonNode edited = call(put("/api/fixed-assets/" + chairId), chair.formatted("600000", "BANK_TRANSFER", "Shop"), adminToken);
        assertEquals(200, status(edited));
        assertEquals("Shop", edited.at("/data/location").asText());
        assertMoney("600000", edited.at("/data/cost"));
        long newEntry = edited.at("/data/acquisitionEntryId").asLong();
        assertNotEquals(firstEntry, newEntry);
        assertEquals(0, new BigDecimal("-600000").compareTo(net(newEntry, "1010")));
        assertEquals(1, jdbc.queryForObject("select count(*) from journal_entries where reverses_entry_id = ?", Integer.class, firstEntry));
        // Only the details changed: no new entry.
        JsonNode renamed = call(put("/api/fixed-assets/" + chairId), chair.formatted("600000", "BANK_TRANSFER", "Store room"), adminToken);
        assertEquals(newEntry, renamed.at("/data/acquisitionEntryId").asLong());

        // The sold laptop: undo the sale, then it's back in use with its depreciation.
        JsonNode back = call(post("/api/fixed-assets/" + computerId + "/reinstate"), "{\"reason\":\"Sale fell through\"}", adminToken);
        assertEquals(200, status(back));
        assertEquals("IN_USE", back.at("/data/status").asText());
        BigDecimal charged = back.at("/data/accumulatedDepreciation").decimalValue();
        assertEquals(0, new BigDecimal("1000000").subtract(charged).compareTo(back.at("/data/bookValue").decimalValue()));

        // Depreciation charged: the price can't change any more, but the useful life can —
        // what's left is spread over the new remaining months.
        String laptop = "{\"name\":\"e2e laptop " + TS + "\",\"category\":\"COMPUTERS\",\"acquisitionDate\":\"" + TODAY.minusMonths(3)
                + "\",\"amountPaid\":%s,\"vatAmount\":180000,\"funding\":\"PAID\",\"paidMethod\":\"CASH\",\"usefulLifeMonths\":%s}";
        assertEquals(409, status(call(put("/api/fixed-assets/" + computerId), laptop.formatted("1500000", "24"), adminToken)));
        JsonNode longer = call(put("/api/fixed-assets/" + computerId), laptop.formatted("1180000", "36"), adminToken);
        assertEquals(200, status(longer));
        long used = ChronoUnit.MONTHS.between(YearMonth.from(TODAY.minusMonths(3)).plusMonths(1), LAST_MONTH.plusMonths(1));
        BigDecimal monthly = new BigDecimal("1000000").subtract(charged).divide(BigDecimal.valueOf(36 - used), 2, java.math.RoundingMode.HALF_UP);
        assertMoney(monthly.toPlainString(), longer.at("/data/monthlyDepreciation"));
        assertEquals(36, longer.at("/data/usefulLifeMonths").asInt());
        assertMoney(charged.toPlainString(), longer.at("/data/accumulatedDepreciation"));
    }
}
