package com.company.tai.accounting;

import com.company.tai.accounting.repository.JournalEntryRepository;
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
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Journal entry reversal (POST /api/journal-entries/{id}/reverse) and the cash-flow statement
 * (GET /api/reports/cash-flow), against the dev Postgres database. Cash-flow checks use March
 * 2001 and compare before/after, so existing data never affects the expected numbers. Every
 * entry created here is removed in {@link #cleanup()}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JournalReversalAndCashFlowIntegrationTest {

    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private JournalEntryRepository journalEntryRepository;

    private static final long TS = System.currentTimeMillis() / 1000;
    private static final String REF = "E2E-JR-" + TS;
    private static final String ACCOUNTANT_EMAIL = "jr-e2e-acct-" + TS + "@tai.local";
    private static final String STOREKEEPER_EMAIL = "jr-e2e-store-" + TS + "@tai.local";
    private static final String WINDOW_START = "2001-03-01";
    private static final String WINDOW_END = "2001-03-31";
    private static final String CLOSE_REFERENCE = "Period close " + WINDOW_START + " to " + WINDOW_END;

    private static String accountantToken;
    private static String storekeeperToken;
    private static final Map<String, Long> accountIds = new HashMap<>();
    private static Long manualEntryId;
    private static JsonNode baseline;

    @AfterAll
    void cleanup() {
        // Reversals first (they reference the originals), then the originals and the test close.
        journalEntryRepository.findAll().stream()
                .filter(je -> je.getReversesEntry() != null && REF.equals(je.getReversesEntry().getReference()))
                .forEach(journalEntryRepository::delete);
        journalEntryRepository.findAll().stream()
                .filter(je -> REF.equals(je.getReference()) || CLOSE_REFERENCE.equals(je.getReference()))
                .forEach(journalEntryRepository::delete);
        for (String email : new String[]{ACCOUNTANT_EMAIL, STOREKEEPER_EMAIL}) {
            userRepository.findByEmail(email).ifPresent(u -> { u.setActive(false); userRepository.save(u); });
        }
    }

    @Test
    @Order(1)
    void setup() throws Exception {
        accountantToken = registerAndLogin(ACCOUNTANT_EMAIL, "ACCOUNTANT");
        storekeeperToken = registerAndLogin(STOREKEEPER_EMAIL, "STOREKEEPER");
        for (JsonNode a : data(get("/api/accounts", accountantToken))) {
            accountIds.put(a.at("/code").asText(), a.at("/id").asLong());
        }
        baseline = data(get("/api/reports/cash-flow?startDate=" + WINDOW_START + "&endDate=" + WINDOW_END, accountantToken));
    }

    // ---------- journal reversal ----------

    @Test
    @Order(10)
    void reverse_manualEntry_swapsEveryLine_andLinksBothWays() throws Exception {
        String today = LocalDate.now().toString();
        JsonNode entry = data(post("/api/journal-entries", accountantToken, entryJson(today, "Misposted rent", "5100", "1000", "100.00")));
        manualEntryId = entry.at("/id").asLong();
        assertTrue(entry.at("/reversible").asBoolean());

        post("/api/journal-entries/" + manualEntryId + "/reverse", storekeeperToken, "{\"reason\":\"x\"}").andExpect(status().isForbidden());
        post("/api/journal-entries/" + manualEntryId + "/reverse", accountantToken, "{}").andExpect(status().isBadRequest());
        post("/api/journal-entries/" + manualEntryId + "/reverse", accountantToken,
                "{\"reason\":\"x\",\"reversalDate\":\"" + LocalDate.now().minusDays(1) + "\"}").andExpect(status().isConflict());
        post("/api/journal-entries/" + manualEntryId + "/reverse", accountantToken,
                "{\"reason\":\"x\",\"reversalDate\":\"" + LocalDate.now().plusDays(1) + "\"}").andExpect(status().isConflict());

        JsonNode reversal = data(post("/api/journal-entries/" + manualEntryId + "/reverse", accountantToken, "{\"reason\":\"Wrong account\"}"));
        assertEquals("REVERSAL", reversal.at("/sourceType").asText());
        assertEquals(manualEntryId.longValue(), reversal.at("/reversesEntryId").asLong());
        assertFalse(reversal.at("/reversible").asBoolean());
        assertTrue(reversal.at("/description").asText().contains("Wrong account"));
        assertEquals(0, new BigDecimal("100.00").compareTo(amountOn(reversal, "5100", "creditAmount")), "Expense now credited");
        assertEquals(0, new BigDecimal("100.00").compareTo(amountOn(reversal, "1000", "debitAmount")), "Cash now debited");

        JsonNode original = data(get("/api/journal-entries/" + manualEntryId, accountantToken));
        assertEquals(reversal.at("/id").asLong(), original.at("/reversedByEntryId").asLong());
        assertFalse(original.at("/reversible").asBoolean());

        // Once only, and a reversal can't itself be reversed.
        post("/api/journal-entries/" + manualEntryId + "/reverse", accountantToken, "{\"reason\":\"again\"}").andExpect(status().isConflict());
        post("/api/journal-entries/" + reversal.at("/id").asLong() + "/reverse", accountantToken, "{\"reason\":\"undo\"}").andExpect(status().isConflict());
    }

    @Test
    @Order(11)
    void reverse_automaticEntries_areRefused() throws Exception {
        JsonNode sales = data(get("/api/journal-entries?sourceType=SALE&size=1", accountantToken));
        if (sales.at("/totalElements").asLong() > 0) {
            long saleEntryId = sales.at("/content/0/id").asLong();
            assertFalse(sales.at("/content/0/reversible").asBoolean());
            String message = objectMapper.readTree(post("/api/journal-entries/" + saleEntryId + "/reverse", accountantToken, "{\"reason\":\"x\"}")
                    .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString()).at("/message").asText();
            assertTrue(message.contains("reverse the sale"), message);
        }
        post("/api/journal-entries/999999999/reverse", accountantToken, "{\"reason\":\"x\"}").andExpect(status().isNotFound());
    }

    // ---------- cash flow ----------

    @Test
    @Order(20)
    void cashFlow_classifiesByWhatIsOnTheOtherSide() throws Exception {
        String d = "2001-03-15";
        post("/api/journal-entries", accountantToken, entryJson(d, "Owner capital injection", "1010", "3000", "10000.00")).andExpect(status().isOk());
        post("/api/journal-entries", accountantToken, entryJson(d, "Delivery truck", "1500", "1010", "4000.00")).andExpect(status().isOk());
        post("/api/journal-entries", accountantToken, entryJson(d, "Office supplies", "5100", "1000", "500.00")).andExpect(status().isOk());
        post("/api/journal-entries", accountantToken, entryJson(d, "Bank to cash", "1000", "1010", "1000.00")).andExpect(status().isOk());
        post("/api/journal-entries", accountantToken, entryJson(d, "Customer settles account", "1000", "1100", "300.00")).andExpect(status().isOk());

        JsonNode after = data(get("/api/reports/cash-flow?startDate=" + WINDOW_START + "&endDate=" + WINDOW_END, accountantToken));

        assertDelta("10000.00", baseline, after, "/financing/total");
        assertDelta("-4000.00", baseline, after, "/investing/total");
        assertDelta("-200.00", baseline, after, "/operating/total");   // -500 expense + 300 collection; the transfer nets out
        assertDelta("5800.00", baseline, after, "/netChange");
        assertDelta("0", baseline, after, "/openingBalance");

        assertEquals(0, lineAmount(after, "financing", "Owner's Equity").subtract(lineAmount(baseline, "financing", "Owner's Equity"))
                .compareTo(new BigDecimal("10000.00")));
        assertEquals(0, lineAmount(after, "investing", "Fixed Assets").subtract(lineAmount(baseline, "investing", "Fixed Assets"))
                .compareTo(new BigDecimal("-4000.00")));
        assertEquals(0, lineAmount(after, "operating", "Collections from customers").subtract(lineAmount(baseline, "operating", "Collections from customers"))
                .compareTo(new BigDecimal("300.00")));

        // Opening + net change = closing, and next month opens where this one closed.
        assertEquals(0, dec(after, "/openingBalance").add(dec(after, "/netChange")).compareTo(dec(after, "/closingBalance")));
        JsonNode april = data(get("/api/reports/cash-flow?startDate=2001-04-01&endDate=2001-04-30", accountantToken));
        assertEquals(0, dec(after, "/closingBalance").compareTo(dec(april, "/openingBalance")));
    }

    @Test
    @Order(21)
    void cashFlow_permissionsAndExport() throws Exception {
        get("/api/reports/cash-flow", storekeeperToken).andExpect(status().isForbidden());
        String csv = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/reports/cash-flow/export?startDate=" + WINDOW_START + "&endDate=" + WINDOW_END)
                        .header("Authorization", "Bearer " + accountantToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(csv.startsWith("Section,Line,Amount"));
        assertTrue(csv.contains("Financing activities,\"Owner's Equity\"") || csv.contains("Financing activities,Owner's Equity"), csv);
        assertTrue(csv.contains("Closing cash balance"));
    }

    @Test
    @Order(30)
    void reversal_cannotBeDatedIntoAClosedPeriod() throws Exception {
        long entryId = data(post("/api/journal-entries", accountantToken, entryJson("2001-03-10", "Late correction", "5100", "1000", "50.00"))).at("/id").asLong();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/journal-entries/close-period")
                        .param("startDate", WINDOW_START).param("endDate", WINDOW_END)
                        .header("Authorization", "Bearer " + accountantToken))
                .andExpect(status().isOk());

        String message = objectMapper.readTree(post("/api/journal-entries/" + entryId + "/reverse", accountantToken,
                        "{\"reason\":\"x\",\"reversalDate\":\"2001-03-20\"}")
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString()).at("/message").asText();
        assertTrue(message.contains("closed"), message);

        // Dated after the close, it goes through.
        post("/api/journal-entries/" + entryId + "/reverse", accountantToken, "{\"reason\":\"after close\"}").andExpect(status().isOk());
    }

    // ---------- helpers ----------

    private String entryJson(String date, String description, String debitCode, String creditCode, String amount) {
        return "{\"entryDate\":\"" + date + "\",\"description\":\"" + description + "\",\"reference\":\"" + REF + "\",\"lines\":["
                + "{\"accountId\":" + accountIds.get(debitCode) + ",\"debitAmount\":" + amount + ",\"creditAmount\":0},"
                + "{\"accountId\":" + accountIds.get(creditCode) + ",\"debitAmount\":0,\"creditAmount\":" + amount + "}]}";
    }

    private static void assertDelta(String expected, JsonNode before, JsonNode after, String path) {
        assertEquals(0, new BigDecimal(expected).compareTo(dec(after, path).subtract(dec(before, path))), "Change in " + path);
    }

    private static BigDecimal lineAmount(JsonNode report, String section, String label) {
        for (JsonNode line : report.at("/" + section + "/lines")) {
            if (label.equals(line.at("/label").asText())) return new BigDecimal(line.at("/amount").asText());
        }
        return BigDecimal.ZERO;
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

    private ResultActions post(String url, String token, String body) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions get(String url, String token) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url)
                .header("Authorization", "Bearer " + token));
    }

    private JsonNode data(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
    }

    private String registerAndLogin(String email, String roleName) throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"JR E2E\",\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}"))
                .andExpect(status().isOk());
        User user = userRepository.findByEmail(email).orElseThrow();
        Role role = roleRepository.findByName(roleName).orElseThrow();
        user.setRoles(new HashSet<>(Set.of(role)));
        userRepository.save(user);
        JsonNode login = objectMapper.readTree(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\",\"password\":\"Passw0rd1\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String verifyBody = "{\"challengeToken\":\"" + login.at("/data/challengeToken").asText()
                + "\",\"code\":\"" + login.at("/data/debugCode").asText() + "\"}";
        return objectMapper.readTree(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON).content(verifyBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data/accessToken").asText();
    }
}
