package com.example.pdf.config;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfSecurityConfigurationTests {
    @ParameterizedTest
    @ValueSource(strings = {"prod", "production", "local"})
    void rejectsMissingCredentialsWhenAuthenticationIsRequired(String profile) {
        var environment = new MockEnvironment()
                .withProperty("pdfcore.auth.enabled", Boolean.toString(profile.equals("local")));
        environment.setActiveProfiles(profile);
        var configuration = new PdfSecurityConfiguration(environment);

        assertThatThrownBy(() -> configuration.pdfCoreUsers(environment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PDFCORE_USERNAME", "PDFCORE_PASSWORD");
    }
}
