package com.example.pdf.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PdfProductionSettingsTests {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void developmentRetainsThePreviousLimits() {
        runner.run(context -> {
            var environment = context.getEnvironment();
            assertThat(environment.getProperty("spring.servlet.multipart.max-file-size")).isEqualTo("25MB");
            assertThat(environment.getProperty("spring.servlet.multipart.max-request-size")).isEqualTo("100MB");
            assertThat(environment.getProperty("pdf.merge.max-files")).isEqualTo("20");
            assertThat(environment.getProperty("pdf.max-concurrent-requests")).isEqualTo("2");
            assertThat(environment.getProperty("server.port")).isEqualTo("8080");
        });
    }

    @Test
    void productionAcceptsEnvironmentOverrides() {
        runner.withPropertyValues("spring.profiles.active=production").withInitializer(context -> {
            context.getEnvironment().getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                    "railwayTestEnvironment", Map.of(
                            "PDFCORE_MAX_FILE_SIZE", "2MB", "PDFCORE_MAX_REQUEST_SIZE", "7MB",
                            "PDFCORE_MAX_MERGE_FILES", "4", "PDFCORE_MAX_CONCURRENT_REQUESTS", "3",
                            "PORT", "8095")));
        }).run(context -> {
            var environment = context.getEnvironment();
            assertThat(environment.getProperty("spring.servlet.multipart.max-file-size")).isEqualTo("2MB");
            assertThat(environment.getProperty("spring.servlet.multipart.max-request-size")).isEqualTo("7MB");
            assertThat(environment.getProperty("pdf.merge.max-files")).isEqualTo("4");
            assertThat(environment.getProperty("pdf.max-concurrent-requests")).isEqualTo("3");
            assertThat(environment.getProperty("server.port")).isEqualTo("8095");
        });
    }
}
