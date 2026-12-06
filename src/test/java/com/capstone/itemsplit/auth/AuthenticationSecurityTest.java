package com.capstone.itemsplit.auth;

import com.capstone.itemsplit.user.User;
import com.capstone.itemsplit.user.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AuthenticationSecurityTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtTokenProvider tokens;
    @Value("${app.jwt.secret}") String secret;

    @ParameterizedTest
    @ValueSource(strings = {"short!", "a-password-that-is-too-long-"})
    void invalidSignupNeverEchoesPassword(String input) throws Exception {
        String password = input.equals("short!") ? input : input.repeat(5);
        String body = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", "security@example.com", "nickname", "review", "password", password))))
            .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(password);
        var details = mapper.readTree(body).path("error").path("details");
        assertThat(details.size()).isEqualTo(1);
        assertThat(details.get(0).path("field").asText()).isEqualTo("password");
        assertThat(details.get(0).path("rejectedValue").isNull()).isTrue();
        assertThat(details.get(0).path("reason").asText()).isNotBlank();
    }

    @Test
    void nonSensitiveValidationDetailsArePreserved() throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", "invalid-email", "nickname", "review", "password", "valid-password"))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].rejectedValue").value("invalid-email"));
    }

    @Test
    void missingTokenIsRejected() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bearer ", "Bearer not-a-jwt", "Basic abc", "Bearer a.b.c"})
    void malformedCredentialsAreRejected(String header) throws Exception {
        mvc.perform(get("/api/auth/me").header("Authorization", header))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    void expiredFutureForgedUnsignedAndTamperedTokensAreRejected() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        String expired = Jwts.builder().subject("1").expiration(Date.from(now.minusSeconds(60))).signWith(key).compact();
        String future = Jwts.builder().subject("1").notBefore(Date.from(now.plusSeconds(3600))).signWith(key).compact();
        String forged = Jwts.builder().subject("1").signWith(Jwts.SIG.HS256.key().build()).compact();
        String unsigned = Jwts.builder().subject("1").compact();
        String valid = Jwts.builder().subject("1").expiration(Date.from(now.plusSeconds(60))).signWith(key).compact();
        String[] parts = valid.split("\\.");
        String changedPayload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"sub\":\"999\"}".getBytes(StandardCharsets.UTF_8));
        String tampered = parts[0] + "." + changedPayload + "." + parts[2];
        for (String token : new String[] {expired, future, forged, unsigned, tampered}) {
            String body = mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"))
                .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain(token, secret);
        }
    }

    @Test
    void validTokenWorksAndLoginFailuresHaveTheSameResponse() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        User user = users.save(User.create(email, encoder.encode("correct-password"), "review"));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokens.createAccessToken(user).accessToken()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value(user.getId()));
        String existing = loginFailure(email);
        String absent = loginFailure(UUID.randomUUID() + "@example.com");
        assertThat(existing).isEqualTo(absent).doesNotContain("wrong-password");
    }

    private String loginFailure(String email) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", email, "password", "wrong-password"))))
            .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
    }
}
