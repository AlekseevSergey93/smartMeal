package org.smart.meal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Registers users and logs them in through the REST API (MockMvc). */
public final class TestUsers {

    /** Listed in {@code smartmeal.security.admin-emails} of the test configuration. */
    public static final String ADMIN_EMAIL = "admin@smartmeal.test";
    private static final String PASSWORD = "secret-password";

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;

    public TestUsers(MockMvc mockMvc, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
    }

    /** Access token of the administrator (registered on first use, the database is shared by tests). */
    public String adminToken() throws Exception {
        return login(ADMIN_EMAIL);
    }

    /** Access token of a new ordinary user. */
    public String userToken() throws Exception {
        return login("user-" + UUID.randomUUID() + "@example.com");
    }

    private String login(String email) throws Exception {
        String credentials = """
                {"email": "%s", "password": "%s"}""".formatted(email, PASSWORD);
        int registered = mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andReturn().getResponse().getStatus();
        if (registered != 201 && registered != 409) {
            throw new IllegalStateException("Registration of " + email + " failed: HTTP " + registered);
        }
        String body = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(credentials))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("accessToken").asText();
    }
}
