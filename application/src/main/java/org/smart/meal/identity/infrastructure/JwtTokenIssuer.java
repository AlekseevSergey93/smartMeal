package org.smart.meal.identity.infrastructure;

import org.smart.meal.identity.Role;
import org.smart.meal.identity.TokenResponse;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Issues access tokens; the user id is the {@code sub} claim. */
@Component
public class JwtTokenIssuer {

    private static final String TOKEN_TYPE = "Bearer";

    private final JwtEncoder encoder;
    private final JwtProperties properties;

    JwtTokenIssuer(JwtEncoder encoder, JwtProperties properties) {
        this.encoder = encoder;
        this.properties = properties;
    }

    /** Claim with the user's roles ({@code ["ADMIN"]}), mapped to {@code ROLE_*} authorities. */
    public static final String ROLES_CLAIM = "roles";

    public TokenResponse issue(UUID userId, Set<Role> roles) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(properties.ttl()))
                .claim(ROLES_CLAIM, roles.stream().map(Role::name).sorted().toList())
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(JwtConfig.ALGORITHM).build(), claims))
                .getTokenValue();
        return new TokenResponse(token, TOKEN_TYPE, properties.ttl().toSeconds());
    }
}
