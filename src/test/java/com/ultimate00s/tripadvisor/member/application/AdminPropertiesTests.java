package com.ultimate00s.tripadvisor.member.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class AdminPropertiesTests {

    private static final String PASSWORD = "admin-password-1";

    @Test
    void bothEmptyMeansNotConfigured() {
        assertThat(new AdminProperties("", "").configured()).isFalse();
        assertThat(new AdminProperties(null, null).configured()).isFalse();
    }

    @Test
    void normalizesEmail() {
        AdminProperties properties = new AdminProperties("  Admin@Example.COM ", PASSWORD);
        assertThat(properties.configured()).isTrue();
        assertThat(properties.email()).isEqualTo("admin@example.com");
    }

    @Test
    void rejectsOnlyOneOfEmailAndPassword() {
        assertInvalid("admin@example.com", "");
        assertInvalid("", PASSWORD);
        assertInvalid("  ", PASSWORD);
    }

    @Test
    void rejectsPasswordOutside8To64() {
        assertInvalid("admin@example.com", "p".repeat(7));
        assertInvalid("admin@example.com", "p".repeat(65));
        assertThat(new AdminProperties("admin@example.com", "p".repeat(8)).configured()).isTrue();
        assertThat(new AdminProperties("admin@example.com", "p".repeat(64)).configured()).isTrue();
    }

    @Test
    void rejectsMalformedOrTooLongEmail() {
        assertInvalid("not-an-email", PASSWORD);
        assertInvalid("a b@example.com", PASSWORD);
        String local = "a".repeat(255 - "@example.com".length());
        assertThat(new AdminProperties(local + "@example.com", PASSWORD).configured()).isTrue();
        assertInvalid("a" + local + "@example.com", PASSWORD);
    }

    private static void assertInvalid(String email, String password) {
        assertThatThrownBy(() -> new AdminProperties(email, password)).isInstanceOf(IllegalArgumentException.class);
    }
}
