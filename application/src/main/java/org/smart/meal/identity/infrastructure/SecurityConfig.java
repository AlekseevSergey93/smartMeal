package org.smart.meal.identity.infrastructure;

import org.smart.meal.identity.Role;
import org.springframework.boot.actuate.autoconfigure.security.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Stateless REST security: a JWT from {@code POST /api/v1/auth/login} is sent as
     * {@code Authorization: Bearer <token>}. Registration, login and catalog reads are public,
 * {@code /api/v1/admin/**} needs the {@code ADMIN} role (see AdminProperties).
     * CSRF protection is not needed: requests are authenticated by the header, not by cookies. The only cookie,
     * the refresh token (ADR-8), is {@code SameSite=Strict} and limited to {@code /api/v1/auth}: another site cannot
     * make the browser send it, and without CORS it could not read the refreshed access token anyway.
     */
    /** {@code roles} claim of the token → {@code ROLE_*} authorities. */
    private static JwtAuthenticationConverter rolesConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtTokenIssuer.ROLES_CLAIM);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Actuator runs on its own loopback / internal container port.
                        .requestMatchers(EndpointRequest.to("health", "prometheus")).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/users", "/api/v1/auth/login", "/api/v1/auth/refresh",
                                "/api/v1/auth/logout").permitAll()
                        // recipe catalog is public read-only data
                        .requestMatchers(HttpMethod.GET, "/api/v1/recipes/**", "/api/v1/ingredients/**", "/api/v1/catalog/**",
                                "/media/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        // store syncs, moderation of product matches
                        .requestMatchers("/api/v1/admin/**").hasRole(Role.ADMIN.name())
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(rolesConverter())))
                .build();
    }
}
