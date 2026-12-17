package org.smart.meal.identity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.smart.meal.identity.domain.RefreshToken;
import org.smart.meal.identity.domain.RefreshTokenRepository;
import org.smart.meal.identity.domain.User;
import org.smart.meal.identity.domain.UserRepository;
import org.smart.meal.identity.infrastructure.AdminProperties;
import org.smart.meal.identity.infrastructure.JwtTokenIssuer;
import org.smart.meal.identity.infrastructure.RefreshTokenProperties;
import org.smart.meal.identity.infrastructure.RefreshTokens;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Email + password sign-in issuing a short-lived JWT access token and a rotating refresh token (ADR-8).
 * A refresh token is single use: each refresh revokes it and issues a successor in the same family.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenIssuer tokenIssuer;
    private final AdminProperties admins;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RefreshTokens refreshTokens;
    private final RefreshTokenProperties refreshProperties;
    /** Compared against when the email is unknown, so the response time does not reveal registered emails. */
    private final String dummyPasswordHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtTokenIssuer tokenIssuer,
                       AdminProperties admins, RefreshTokenRepository refreshTokenRepository,
                       RefreshTokens refreshTokens, RefreshTokenProperties refreshProperties) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenIssuer = tokenIssuer;
        this.admins = admins;
        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshTokens = refreshTokens;
        this.refreshProperties = refreshProperties;
        this.dummyPasswordHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    /** Starts a new session (refresh token family). */
    @Transactional
    public AuthSession login(LoginRequest request) {
        Optional<User> user = userRepository.findByEmail(request.email());
        String hash = user.map(User::getPasswordHash).orElse(dummyPasswordHash);
        boolean matches = passwordEncoder.matches(request.password(), hash);
        if (user.isEmpty() || !matches) {
            throw new InvalidCredentialsException();
        }
        Instant now = Instant.now();
        refreshTokenRepository.deleteExpired(user.get().getId(), now);
        return issue(user.get(), UUID.randomUUID(), now).session();
    }

    /**
     * Exchanges a refresh token for a new access token and a new refresh token (rotation). Roles are computed
     * again, so a change of the administrator list applies on the next refresh.
     * <p>
     * A revoked token used again within {@code reuse-interval} after rotation is a race of two tabs (both sent the
     * same cookie): a sibling token is issued. Later reuse means the token leaked: the whole family is revoked,
     * the thief and the owner both have to sign in again. Not rolled back on the exception: the revocation stays.
     */
    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public AuthSession refresh(String rawToken) {
        RefreshToken token = find(rawToken).orElseThrow(InvalidRefreshTokenException::new);
        Instant now = Instant.now();
        if (token.isExpired(now)) {
            throw new InvalidRefreshTokenException();
        }
        if (token.isRevoked()) {
            boolean race = token.getReplacedBy() != null
                    && token.getRevokedAt().plus(refreshProperties.reuseInterval()).isAfter(now);
            if (!race) {
                log.warn("Reuse of a revoked refresh token: revoking session family {} of user {}",
                        token.getFamilyId(), token.getUserId());
                refreshTokenRepository.revokeFamily(token.getFamilyId(), now);
                throw new InvalidRefreshTokenException();
            }
        }
        User user = userRepository.findById(token.getUserId()).orElseThrow(InvalidRefreshTokenException::new);
        Issued issued = issue(user, token.getFamilyId(), now);
        if (!token.isRevoked()) {
            token.replaceWith(issued.token(), now);
        }
        return issued.session();
    }

    /** Ends the session: all tokens of the family are revoked. An unknown token is ignored (already signed out). */
    @Transactional
    public void logout(String rawToken) {
        find(rawToken).ifPresent(token -> refreshTokenRepository.revokeFamily(token.getFamilyId(), Instant.now()));
    }

    private Optional<RefreshToken> find(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        return refreshTokenRepository.findByTokenHash(refreshTokens.hash(rawToken));
    }

    private Issued issue(User user, UUID familyId, Instant now) {
        String raw = refreshTokens.generate();
        RefreshToken token = refreshTokenRepository.save(new RefreshToken(user.getId(), familyId,
                refreshTokens.hash(raw), now, now.plus(refreshProperties.ttl())));
        TokenResponse access = tokenIssuer.issue(user.getId(), roles(user.getEmail()));
        return new Issued(new AuthSession(access, raw, refreshProperties.ttl()), token);
    }

    private record Issued(AuthSession session, RefreshToken token) {
    }

    /** Every user has {@code USER}; administrators (by email, see AdminProperties) also {@code ADMIN}. */
    Set<Role> roles(String email) {
        return admins.isAdmin(email) ? EnumSet.of(Role.USER, Role.ADMIN) : EnumSet.of(Role.USER);
    }
}
