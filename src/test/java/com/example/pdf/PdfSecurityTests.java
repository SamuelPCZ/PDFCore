package com.example.pdf;

import com.jayway.jsonpath.JsonPath;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "pdfcore.auth.enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("prod")
class PdfSecurityTests {
    private static final String USERNAME = UUID.randomUUID().toString();
    private static final String PASSWORD = UUID.randomUUID().toString();

    @TempDir
    static Path directory;

    @Autowired
    private MockMvc mvc;

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void configuration(DynamicPropertyRegistry registry) {
        registry.add("PDFCORE_USERNAME", () -> USERNAME);
        registry.add("PDFCORE_PASSWORD", () -> PASSWORD);
        registry.add("storage.location", () -> directory.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/index.html", "/favicon.png", "/api/csrf", "/api/pdf/limits"})
    void requiresCredentialsForFrontendAndToken(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Basic realm=\"PDFCore\"")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"merge", "split", "extract", "reorder", "preview", "page-count", "page-previews"})
    void requiresCredentialsForEveryPdfOperation(String operation) throws Exception {
        mvc.perform(multipart("/api/pdf/" + operation))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists(HttpHeaders.WWW_AUTHENTICATE));
    }

    @Test
    void acceptsValidCredentialsAndRejectsInvalidCredentials() throws Exception {
        mvc.perform(get("/index.html").header(HttpHeaders.AUTHORIZATION, basic(PASSWORD)))
                .andExpect(status().isOk());
        mvc.perform(get("/").header(HttpHeaders.AUTHORIZATION, basic(UUID.randomUUID().toString())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void advertisesTheEffectiveProductionUploadLimits() throws Exception {
        mvc.perform(get("/api/pdf/limits").header(HttpHeaders.AUTHORIZATION, basic(PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.maxFileBytes").value(10 * 1024 * 1024))
                .andExpect(jsonPath("$.maxRequestBytes").value(30 * 1024 * 1024))
                .andExpect(jsonPath("$.maxMergeFiles").value(10));
    }

    @Test
    void postRequiresBothBasicCredentialsAndSessionBoundCsrfHeader() throws Exception {
        var output = new ByteArrayOutputStream();
        try (var document = new PDDocument()) {
            document.addPage(new PDPage());
            document.save(output);
        }
        var upload = new MockMultipartFile("file", "source.pdf", "application/pdf", output.toByteArray());
        String authorization = basic(PASSWORD);
        var csrf = mvc.perform(get("/api/csrf").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn();
        var session = (MockHttpSession) csrf.getRequest().getSession(false);
        assertThat(session).isNotNull();
        String body = csrf.getResponse().getContentAsString();
        String name = JsonPath.read(body, "$.headerName");
        String token = JsonPath.read(body, "$.token");

        mvc.perform(multipart("/api/pdf/page-count").file(upload).session(session).header(name, token))
                .andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/pdf/page-count").file(upload).session(session)
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/pdf/page-count").file(upload).session(session)
                        .header(HttpHeaders.AUTHORIZATION, authorization).header(name, token + "invalid"))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/pdf/page-count").file(upload)
                        .header(HttpHeaders.AUTHORIZATION, authorization).header(name, token))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/pdf/page-count").file(upload).session(session)
                        .header(HttpHeaders.AUTHORIZATION, authorization).header(name, token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pageCount").value(1));
    }

    @Test
    void productionRejectsOversizedFilesAndRequestsOverHttp() throws Exception {
        try (var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            var perFileCsrf = fetchCsrf(client);
            assertThat(upload(client, perFileCsrf.body(), sessionCookie(perFileCsrf), 11, 1)).isEqualTo(413);
            var perRequestCsrf = fetchCsrf(client);
            assertThat(oversizedContentLength(perRequestCsrf.body(), sessionCookie(perRequestCsrf)))
                    .startsWith("HTTP/1.1 413");
        }
    }

    private HttpResponse<String> fetchCsrf(HttpClient client) throws Exception {
        var response = client.send(HttpRequest.newBuilder(uri("/api/csrf"))
                .header(HttpHeaders.AUTHORIZATION, basic(PASSWORD)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response;
    }

    private String sessionCookie(HttpResponse<?> response) {
        return response.headers().firstValue(HttpHeaders.SET_COOKIE).orElseThrow().split(";", 2)[0];
    }

    private String oversizedContentLength(String csrf, String cookie) throws Exception {
        String name = JsonPath.read(csrf, "$.headerName");
        String token = JsonPath.read(csrf, "$.token");
        try (var socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10_000);
            String headers = "POST /api/pdf/merge HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nAuthorization: " + basic(PASSWORD) + "\r\nCookie: " + cookie
                    + "\r\n" + name + ": " + token
                    + "\r\nContent-Type: multipart/form-data; boundary=pdfcore-test"
                    + "\r\nContent-Length: " + (30L * 1024 * 1024 + 1)
                    + "\r\nExpect: 100-continue\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
            var response = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            String statusLine = response.readLine();
            if (statusLine != null && statusLine.startsWith("HTTP/1.1 100")) {
                assertThat(response.readLine()).isEmpty();
                statusLine = response.readLine();
            }
            return statusLine;
        }
    }

    private int upload(HttpClient client, String csrf, String cookie, int fileMiB, int fileCount) throws Exception {
        var parts = new ArrayList<HttpRequest.BodyPublisher>();
        var file = HttpRequest.BodyPublishers.ofByteArray(new byte[fileMiB * 1024 * 1024]);
        for (int index = 0; index < fileCount; index++) {
            parts.add(HttpRequest.BodyPublishers.ofString("--pdfcore-test\r\n"
                    + "Content-Disposition: form-data; name=\"files\"; filename=\"large.pdf\"\r\n"
                    + "Content-Type: application/pdf\r\n\r\n"));
            parts.add(file);
            parts.add(HttpRequest.BodyPublishers.ofString("\r\n"));
        }
        parts.add(HttpRequest.BodyPublishers.ofString("--pdfcore-test--\r\n"));
        String name = JsonPath.read(csrf, "$.headerName");
        String token = JsonPath.read(csrf, "$.token");
        var request = HttpRequest.newBuilder(uri("/api/pdf/merge"))
                .timeout(Duration.ofSeconds(15))
                .expectContinue(true)
                .header(HttpHeaders.AUTHORIZATION, basic(PASSWORD))
                .header(HttpHeaders.COOKIE, cookie)
                .header(HttpHeaders.CONTENT_TYPE, "multipart/form-data; boundary=pdfcore-test")
                .header(name, token)
                .POST(HttpRequest.BodyPublishers.concat(parts.toArray(HttpRequest.BodyPublisher[]::new)))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void productionAllowsTenMergeFilesAndRejectsEleven() throws Exception {
        checkMerge(10, 200);
        checkMerge(11, 400);
    }

    private void checkMerge(int count, int expected) throws Exception {
        String authorization = basic(PASSWORD);
        var csrf = mvc.perform(get("/api/csrf").header(HttpHeaders.AUTHORIZATION, authorization)).andReturn();
        String body = csrf.getResponse().getContentAsString();
        var request = multipart("/api/pdf/merge").session((MockHttpSession) csrf.getRequest().getSession(false))
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .header(JsonPath.<String>read(body, "$.headerName"), JsonPath.<String>read(body, "$.token"));
        var upload = new MockMultipartFile("files", "source.pdf", "application/pdf", singlePage());
        for (int index = 0; index < count; index++) {
            request.file(upload);
        }
        mvc.perform(request).andExpect(status().is(expected));
    }

    @Test
    void productionRejectsASecondSimultaneousOperation() throws Exception {
        String authorization = basic(PASSWORD);
        var csrf = mvc.perform(get("/api/csrf").header(HttpHeaders.AUTHORIZATION, authorization)).andReturn();
        var session = (MockHttpSession) csrf.getRequest().getSession(false);
        String body = csrf.getResponse().getContentAsString();
        String name = JsonPath.read(body, "$.headerName");
        String token = JsonPath.read(body, "$.token");
        var active = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var upload = new MockMultipartFile("file", "source.pdf", "application/pdf", singlePage()) {
            @Override
            public InputStream getInputStream() throws java.io.IOException {
                active.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) {
                        throw new java.io.IOException("Timed out waiting for the competing request");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new java.io.IOException(e);
                }
                return super.getInputStream();
            }
        };
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> mvc.perform(multipart("/api/pdf/page-count").file(upload)
                            .session(session).header(HttpHeaders.AUTHORIZATION, authorization).header(name, token))
                    .andExpect(status().isOk()));
            try {
                assertThat(active.await(5, TimeUnit.SECONDS)).isTrue();
                mvc.perform(multipart("/api/pdf/page-count").file(upload).session(session)
                                .header(HttpHeaders.AUTHORIZATION, authorization).header(name, token))
                        .andExpect(status().isTooManyRequests());
            } finally {
                release.countDown();
            }
            first.get(5, TimeUnit.SECONDS);
        }
    }

    private URI uri(String endpoint) {
        return URI.create("http://127.0.0.1:" + port + endpoint);
    }

    private byte[] singlePage() throws Exception {
        var output = new ByteArrayOutputStream();
        try (var document = new PDDocument()) {
            document.addPage(new PDPage());
            document.save(output);
        }
        return output.toByteArray();
    }

    private String basic(String password) {
        return "Basic " + Base64.getEncoder().encodeToString((USERNAME + ":" + password)
                .getBytes(StandardCharsets.UTF_8));
    }
}
