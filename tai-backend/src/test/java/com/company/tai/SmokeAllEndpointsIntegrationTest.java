package com.company.tai;

import com.company.tai.user.entity.Role;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.RoleRepository;
import com.company.tai.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Opens every GET endpoint in the API as an administrator — every list, detail page, report,
 * export, forecast and dashboard — with realistic parameters and real record ids, and fails if
 * any of them errors on the server (5xx). Read-only: it changes nothing except its own login user.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SmokeAllEndpointsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping mappings;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String ADMIN = "smoke-admin-" + System.currentTimeMillis() / 1000 + "@tai.local";

    // First path segment after /api -> table holding real ids for its {id}.
    private static final Map<String, String> TABLE_FOR = Map.ofEntries(
            Map.entry("products", "products"), Map.entry("sales", "sales"), Map.entry("purchase-orders", "purchase_orders"),
            Map.entry("customers", "customers"), Map.entry("suppliers", "suppliers"), Map.entry("warehouses", "warehouses"),
            Map.entry("categories", "categories"), Map.entry("brands", "brands"), Map.entry("users", "users"),
            Map.entry("accounts", "accounts"), Map.entry("journal-entries", "journal_entries"),
            Map.entry("stock-requests", "stock_requests"), Map.entry("sales-returns", "sales_returns"),
            Map.entry("purchase-returns", "purchase_returns"), Map.entry("roles", "roles"), Map.entry("branches", "branches"),
            Map.entry("anomalies", "stock_anomalies"), Map.entry("reorder-suggestions", "reorder_suggestions"));

    @AfterAll
    void cleanup() {
        userRepository.findByEmail(ADMIN).ifPresent(u -> { u.setActive(false); userRepository.save(u); });
    }

    @Test
    void everyGetEndpoint_answersWithoutAServerError() throws Exception {
        String token = loginAsAdmin();
        LocalDate today = LocalDate.now();
        Long productId = firstId("products");
        Long warehouseId = firstId("warehouses");

        Set<String> paths = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, ?> e : mappings.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = e.getKey();
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            if (!methods.isEmpty() && !methods.contains(RequestMethod.GET)) continue;
            for (String p : info.getPatternValues()) if (p.startsWith("/api/")) paths.add(p);
        }

        // SMOKE_RECORD=<file>: also save every JSON answer, so the web app's pages can be checked
        // against real responses (see the frontend page check).
        String recordTo = System.getenv("SMOKE_RECORD");
        Map<String, JsonNode> recorded = recordTo != null ? new java.util.TreeMap<>() : null;
        List<String> failures = new ArrayList<>();
        List<String> report = new ArrayList<>();
        for (String pattern : paths) {
            String url = resolve(pattern, productId, warehouseId);
            if (url == null) {
                report.add("SKIP  " + pattern + " (no record to open)");
                continue;
            }
            var request = get(url).header("Authorization", "Bearer " + token)
                    .param("startDate", today.minusDays(90).toString()).param("endDate", today.toString())
                    .param("date", today.toString()).param("asOfDate", today.toString())
                    .param("days", "30").param("productId", String.valueOf(productId))
                    .param("horizon", "week");
            int status;
            try {
                var response = mockMvc.perform(request).andReturn().getResponse();
                status = response.getStatus();
                if (recorded != null && status == 200 && response.getContentType() != null && response.getContentType().contains("json")) {
                    recorded.put(url, objectMapper.readTree(response.getContentAsString()));
                }
            } catch (Exception ex) {
                status = 500;
                failures.add(url + " threw " + ex);
            }
            report.add(String.format("%-5d %s", status, url));
            if (status >= 500) failures.add(status + " " + url);
        }
        report.forEach(System.out::println);
        if (recorded != null) objectMapper.writeValue(new java.io.File(recordTo), recorded);
        System.out.println("SMOKE: " + paths.size() + " GET endpoints checked, " + failures.size() + " server errors");
        assertTrue(failures.isEmpty(), "Endpoints failing with a server error:\n" + String.join("\n", failures));
    }

    private String resolve(String pattern, Long productId, Long warehouseId) {
        if (!pattern.contains("{")) return pattern;
        String[] parts = pattern.substring("/api/".length()).split("/");
        String url = pattern;
        for (String var : List.of("productId", "warehouseId", "saleId", "poId", "id", "lineId")) {
            String token = "{" + var + "}";
            if (!url.contains(token)) continue;
            Long value = switch (var) {
                case "productId" -> productId;
                case "warehouseId" -> warehouseId;
                case "saleId" -> firstId("sales");
                case "poId" -> firstId("purchase_orders");
                case "lineId" -> 1L;
                default -> TABLE_FOR.containsKey(parts[0]) ? firstId(TABLE_FOR.get(parts[0])) : null;
            };
            if (value == null) return null;
            url = url.replace(token, String.valueOf(value));
        }
        return url.contains("{") ? null : url;
    }

    private Long firstId(String table) {
        try {
            return jdbc.queryForObject("SELECT MIN(id) FROM " + table, Long.class);
        } catch (Exception e) {
            return null;
        }
    }

    private String loginAsAdmin() throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Smoke Test\",\"email\":\"" + ADMIN + "\",\"password\":\"Passw0rd1\"}"));
        User user = userRepository.findByEmail(ADMIN).orElseThrow();
        Role admin = roleRepository.findByName("ADMIN").orElseThrow();
        user.setRoles(new HashSet<>(Set.of(admin)));
        userRepository.save(user);
        JsonNode login = objectMapper.readTree(mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + ADMIN + "\",\"password\":\"Passw0rd1\"}")).andReturn().getResponse().getContentAsString()).at("/data");
        JsonNode verified = objectMapper.readTree(mockMvc.perform(post("/api/auth/verify-otp").contentType(MediaType.APPLICATION_JSON)
                .content("{\"challengeToken\":\"" + login.at("/challengeToken").asText() + "\",\"code\":\"" + login.at("/debugCode").asText() + "\"}"))
                .andReturn().getResponse().getContentAsString()).at("/data");
        return verified.at("/accessToken").asText();
    }
}
