package org.smart.meal.identity.infrastructure;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AdminPropertiesTest {

    @Test
    void adminIsMatchedByEmailIgnoringCaseAndSpaces() {
        AdminProperties admins = new AdminProperties(List.of(" Admin@Example.com ", "ops@example.com"));

        assertThat(admins.isAdmin("admin@example.com")).isTrue();
        assertThat(admins.isAdmin("OPS@example.com")).isTrue();
        assertThat(admins.isAdmin("user@example.com")).isFalse();
        assertThat(admins.isAdmin(null)).isFalse();
    }

    @Test
    void noAdminsByDefault() {
        assertThat(new AdminProperties(null).isAdmin("admin@example.com")).isFalse();
        assertThat(new AdminProperties(List.of("")).isAdmin("")).isFalse();
    }
}
