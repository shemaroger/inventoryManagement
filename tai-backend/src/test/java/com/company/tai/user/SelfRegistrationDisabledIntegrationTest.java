package com.company.tai.user;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The production default: public sign-up is off. (The rest of the suite switches it on via the
 * Surefire configuration so tests can create their own users.)
 */
@SpringBootTest(properties = "app.auth.self-registration-enabled=false")
@AutoConfigureMockMvc
class SelfRegistrationDisabledIntegrationTest {

    @Autowired private MockMvc mockMvc;

    @Test
    void register_isRefused_whenSelfRegistrationIsOff() throws Exception {
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nobody\",\"email\":\"nobody-" + System.nanoTime() + "@tai.local\",\"password\":\"Passw0rd1\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("administrator")));
    }
}
