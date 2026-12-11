package com.educational.platform.users.security;

import com.educational.platform.security.JwtTokenValidationException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.env.RandomValuePropertySource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.util.PlaceholderResolutionException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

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
        contextRunner
                .withInitializer(context -> {
                    final var propertySources = context.getEnvironment().getPropertySources();
                    propertySources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                    propertySources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                })
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(PlaceholderResolutionException.class)
                            .hasMessageContaining("security.jwt.token.secret-key");
                });
    }

    @Test
    void startup_secretKeyTooShort_fails() {
        contextRunner
                .withPropertyValues("security.jwt.token.secret-key=secret-key")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("security.jwt.token.secret-key")
                            .hasMessageContaining("32 bytes");
                });
    }

    @Test
    void startup_secretKeyBlank_fails() {
        contextRunner
                .withPropertyValues("security.jwt.token.secret-key=   ")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("security.jwt.token.secret-key")
                            .hasMessageContaining("32 bytes");
                });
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
    void startup_secretKeyFromEnvironmentVariable_issuesAndValidatesTokens() {
        // given
        contextRunner
                .withInitializer(context -> {
                    final var propertySources = context.getEnvironment().getPropertySources();
                    propertySources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                    propertySources.replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                            new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                                    Map.of("SECURITY_JWT_TOKEN_SECRET_KEY", CONFIGURED_KEY)));
                })
                .run(context -> {
                    // when
                    assertThat(context).hasNotFailed();
                    final JwtTokenProvider provider = context.getBean(JwtTokenProvider.class);
                    final String token = provider.createToken("student", List.of());

                    // then
                    final var claims = Jwts.parser()
                            .setSigningKey(CONFIGURED_KEY.getBytes(StandardCharsets.UTF_8))
                            .parseClaimsJws(token);
                    assertThat(claims.getBody().getSubject()).isEqualTo("student");
                });
    }

    @Test
    void startup_randomValuePlaceholderKeyUsedByTestResources_startsWithIndependentKeys() {
        // given
        final ApplicationContextRunner randomKeyRunner = contextRunner
                .withInitializer(context -> RandomValuePropertySource.addToEnvironment(context.getEnvironment()))
                .withPropertyValues("security.jwt.token.secret-key=${random.value}${random.value}");

        randomKeyRunner.run(first -> randomKeyRunner.run(second -> {
            // when
            assertThat(first).hasNotFailed();
            assertThat(second).hasNotFailed();
            final JwtTokenProvider firstProvider = first.getBean(JwtTokenProvider.class);
            final JwtTokenProvider secondProvider = second.getBean(JwtTokenProvider.class);
            final String token = firstProvider.createToken("student", List.of());

            // then
            assertThat(firstProvider.validateToken(token)).isTrue();
            assertThatThrownBy(() -> secondProvider.validateToken(token))
                    .isInstanceOf(JwtTokenValidationException.class);
        }));
    }

    @Test
    void startup_expireLengthNotConfigured_keepsOneHourDefault() {
        // given
        contextRunner
                .withInitializer(context -> {
                    final var propertySources = context.getEnvironment().getPropertySources();
                    propertySources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                    propertySources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                })
                .withPropertyValues("security.jwt.token.secret-key=" + CONFIGURED_KEY)
                .run(context -> {
                    final JwtTokenProvider provider = context.getBean(JwtTokenProvider.class);

                    // when
                    final String token = provider.createToken("student", List.of());

                    // then
                    final var body = Jwts.parser()
                            .setSigningKey(CONFIGURED_KEY.getBytes(StandardCharsets.UTF_8))
                            .parseClaimsJws(token)
                            .getBody();
                    assertThat(body.getExpiration().getTime() - body.getIssuedAt().getTime()).isEqualTo(3_600_000L);
                });
    }

    @ParameterizedTest
    @NullAndEmptySource
    @MethodSource("invalidSecretKeys")
    void constructor_invalidSecretKey_throwsWithConfigurationGuidance(String secretKey) {
        final MyUserDetails userDetails = mock(MyUserDetails.class);

        assertThatThrownBy(() -> new JwtTokenProvider(userDetails, 3_600_000, secretKey))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("security.jwt.token.secret-key")
                .hasMessageContaining("32 bytes");
    }

    private static Stream<String> invalidSecretKeys() {
        return Stream.of(
                " ".repeat(32),
                "\u2003".repeat(11),
                "a".repeat(31),
                "é".repeat(15) + "a"
        );
    }

    @ParameterizedTest
    @MethodSource("minimumLengthSecretKeys")
    void createToken_secretKeyIsExactly32Bytes_signsWithConfiguredUtf8Bytes(String secretKey) {
        final JwtTokenProvider provider = new JwtTokenProvider(mock(MyUserDetails.class), 3_600_000, secretKey);
        final String token = provider.createToken("student", List.of());

        final var claims = Jwts.parser()
                .setSigningKey(secretKey.getBytes(StandardCharsets.UTF_8))
                .parseClaimsJws(token);

        assertThat(claims.getHeader().getAlgorithm()).isEqualTo("HS256");
        assertThat(claims.getBody().getSubject()).isEqualTo("student");
    }

    private static Stream<String> minimumLengthSecretKeys() {
        return Stream.of(
                "a".repeat(32),
                "é".repeat(16),
                " " + "a".repeat(30) + " "
        );
    }

    @Test
    void validateToken_tokenIssuedWithDifferentConfiguredKey_rejected() {
        final MyUserDetails userDetails = mock(MyUserDetails.class);
        final JwtTokenProvider issuer = new JwtTokenProvider(userDetails, 3_600_000, "a".repeat(32));
        final JwtTokenProvider verifier = new JwtTokenProvider(userDetails, 3_600_000, "b".repeat(32));
        final String token = issuer.createToken("student", List.of());

        assertThat(issuer.validateToken(token)).isTrue();
        assertThatThrownBy(() -> verifier.validateToken(token))
                .isInstanceOf(JwtTokenValidationException.class);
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
