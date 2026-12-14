package org.smart.meal.identity;

import org.smart.meal.identity.domain.User;
import org.smart.meal.identity.domain.UserRepository;
import org.smart.meal.identity.infrastructure.AdminProperties;
import org.smart.meal.identity.infrastructure.JwtTokenIssuer;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/** Email + password login issuing a JWT access token. */
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenIssuer tokenIssuer;
    private final AdminProperties admins;
    /** Compared against when the email is unknown, so the response time does not reveal registered emails. */
    private final String dummyPasswordHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtTokenIssuer tokenIssuer,
                       AdminProperties admins) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenIssuer = tokenIssuer;
        this.admins = admins;
        this.dummyPasswordHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest request) {
        Optional<User> user = userRepository.findByEmail(request.email());
        String hash = user.map(User::getPasswordHash).orElse(dummyPasswordHash);
        boolean matches = passwordEncoder.matches(request.password(), hash);
        if (user.isEmpty() || !matches) {
            throw new InvalidCredentialsException();
        }
        return tokenIssuer.issue(user.get().getId(), roles(user.get().getEmail()));
    }

    /** Every user has {@code USER}; administrators (by email, see AdminProperties) also {@code ADMIN}. */
    Set<Role> roles(String email) {
        return admins.isAdmin(email) ? EnumSet.of(Role.USER, Role.ADMIN) : EnumSet.of(Role.USER);
    }
}
