package org.smart.meal.identity.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.smart.meal.TestcontainersConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Refresh token in an HttpOnly cookie: rotation, reuse detection, sign-out (ADR-8). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthControllerTest {

    private static final String COOKIE = "smartmeal_refresh";
    private static final String PASSWORD = "secret-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    private String email;

    @BeforeEach
    void register() throws Exception {
        email = "auth-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/api/v1/users").contentType(MediaType.APPLICATION_JSON).content(credentials()))
                .andExpect(status().isCreated());
    }

    @Test
    void loginSetsRefreshTokenOnlyInHttpOnlyCookie() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(credentials()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.expiresInSeconds").value(900))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn().getResponse();

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE))
                .startsWith(COOKIE + "=")
                .contains("Path=/api/v1/auth", "Max-Age=2592000", "Secure", "HttpOnly", "SameSite=Strict");
    }

    @Test
    void refreshRotatesTheTokenAndIssuesWorkingAccessToken() throws Exception {
        String first = login();

        MockHttpServletResponse response = refresh(first).andExpect(status().isOk()).andReturn().getResponse();
        String second = response.getCookie(COOKIE).getValue();
        String accessToken = objectMapper.readTree(response.getContentAsString()).get("accessToken").asText();

        assertThat(second).isNotBlank().isNotEqualTo(first);
        mockMvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
        refresh(second).andExpect(status().isOk());
    }

    @Test
    void refreshWithoutCookieOrWithUnknownTokenIsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")).andExpect(status().isUnauthorized());
        refresh("unknown-token").andExpect(status().isUnauthorized());
    }

    @Test
    void reuseOfRotatedTokenRevokesTheWholeSession() throws Exception {
        String first = login();
        String second = refresh(first).andReturn().getResponse().getCookie(COOKIE).getValue();
        // the rotation happened long ago: not a race of two tabs any more
        jdbc.update("update refresh_token set revoked_at = now() - interval '1 minute' where revoked_at is not null "
                + "and user_id = (select id from users where email = ?)", email);

        MockHttpServletResponse stolen = refresh(first).andExpect(status().isUnauthorized()).andReturn().getResponse();

        assertThat(stolen.getCookie(COOKIE).getMaxAge()).isZero();
        refresh(second).andExpect(status().isUnauthorized());
    }

    @Test
    void reuseRightAfterRotationIsTreatedAsRaceOfTwoTabs() throws Exception {
        String first = login();
        String second = refresh(first).andReturn().getResponse().getCookie(COOKIE).getValue();

        String sibling = refresh(first).andExpect(status().isOk()).andReturn().getResponse().getCookie(COOKIE).getValue();

        assertThat(sibling).isNotEqualTo(second);
        refresh(second).andExpect(status().isOk());
        refresh(sibling).andExpect(status().isOk());
    }

    @Test
    void expiredTokenIsUnauthorized() throws Exception {
        String token = login();
        jdbc.update("update refresh_token set expires_at = now() - interval '1 second' "
                + "where user_id = (select id from users where email = ?)", email);

        refresh(token).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheSessionAndClearsTheCookie() throws Exception {
        String first = login();
        String second = refresh(first).andReturn().getResponse().getCookie(COOKIE).getValue();

        MockHttpServletResponse response = mockMvc.perform(post("/api/v1/auth/logout").cookie(new Cookie(COOKIE, second)))
                .andExpect(status().isNoContent())
                .andReturn().getResponse();

        assertThat(response.getCookie(COOKIE).getMaxAge()).isZero();
        refresh(second).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/logout")).andExpect(status().isNoContent());
    }

    // --- helpers --------------------------------------------------------------------------------

    private String login() throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(credentials()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie(COOKIE).getValue();
    }

    private ResultActions refresh(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, token)));
    }

    private String credentials() {
        return """
                {"email": "%s", "password": "%s"}
                """.formatted(email, PASSWORD);
    }
}
