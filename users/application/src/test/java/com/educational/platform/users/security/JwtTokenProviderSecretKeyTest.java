package com.educational.platform.users.security;

import com.educational.platform.security.JwtTokenValidationException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Regression tests for the JWT signing key configuration (CWE-798, hardcoded default signing key).
 */
public class JwtTokenProviderSecretKeyTest {

    private static final String CONFIGURED_KEY = UUID.randomUUID() + "-" + UUID.randomUUID();

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withBean(MyUserDetails.class, () -> mock(MyUserDetails.class))
            .withUserConfiguration(JwtTokenProvider.class);

    @Test
    void startup_secretKeyNotConfigured_fails() {
        contextRunner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void startup_secretKeyTooShort_fails() {
        contextRunner
                .withPropertyValues("security.jwt.token.secret-key=secret-key")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void startup_secretKeyBlank_fails() {
        contextRunner
                .withPropertyValues("security.jwt.token.secret-key=   ")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void startup_secretKeyConfigured_issuesAndValidatesTokens() {
        contextRunner
                .withPropertyValues("security.jwt.token.secret-key=" + CONFIGURED_KEY)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    final JwtTokenProvider provider = context.getBean(JwtTokenProvider.class);
                    final String token = provider.createToken("student", List.of());

                    assertThat(provider.validateToken(token)).isTrue();
                    assertThat(provider.getUsername(token)).isEqualTo("student");
                });
    }

    @Test
    void validateToken_tokenForgedWithFormerDefaultKey_rejected() {
        final String forgedToken = Jwts.builder()
                .setSubject("admin")
                .setExpiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(SignatureAlgorithm.HS256,
                        Base64.getEncoder().encodeToString("secret-key".getBytes(StandardCharsets.UTF_8)))
                .compact();

        contextRunner
                .withPropertyValues("security.jwt.token.secret-key=" + CONFIGURED_KEY)
                .run(context -> {
                    final JwtTokenProvider provider = context.getBean(JwtTokenProvider.class);

                    assertThatThrownBy(() -> provider.validateToken(forgedToken))
                            .isInstanceOf(JwtTokenValidationException.class);
                });
    }

}
