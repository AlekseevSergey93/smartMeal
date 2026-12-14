package org.smart.meal.identity.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Administrators: users whose email is listed in {@code smartmeal.security.admin-emails}
 * ({@code SMARTMEAL_ADMIN_EMAILS}, comma separated; case-insensitive). The role is put into the token at login,
 * so a change of the list applies to new tokens.
 */
@ConfigurationProperties(prefix = "smartmeal.security")
public record AdminProperties(List<String> adminEmails) {

    public AdminProperties {
        adminEmails = adminEmails == null ? List.of() : List.copyOf(adminEmails);
    }

    public boolean isAdmin(String email) {
        if (email == null || email.isBlank()) {
            return false;
        }
        String normalized = email.strip();
        return adminEmails.stream().map(String::strip).anyMatch(normalized::equalsIgnoreCase);
    }
}
