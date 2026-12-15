package com.example.pdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PdfApplicationTests {

    @TempDir
    static Path tempDir;

    @Autowired
    private MockMvc mvc;

    @DynamicPropertySource
    static void configureStorage(DynamicPropertyRegistry registry) {
        registry.add("storage.location", () -> uploadDirectory().toString());
    }

    @Test
    void contextLoadsAndCreatesUploadDirectory() {
        assertThat(uploadDirectory()).isDirectory();
    }

    @Test
    void splitRejectsEmptyAndMissingUploadsWithoutInternalDetails() throws Exception {
        mvc.perform(multipart("/api/pdf/split")
                        .file(new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0]))
                        .param("pagesPerFile", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Selecciona un PDF que no esté vacío."));
        mvc.perform(multipart("/api/pdf/split").param("pagesPerFile", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("La solicitud no es válida para esta operación."));
        assertStorageIsEmpty();
    }

    @Test
    void mergeEnforcesTheMaximumBeforeStoringUploads() throws Exception {
        var request = multipart("/api/pdf/merge");
        var upload = pdf("files", "same.pdf", 1);
        for (int i = 0; i < 20; i++) {
            request.file(upload);
        }
        byte[] response = mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(pageCount(response)).isEqualTo(20);
        mvc.perform(request.file(upload)).andExpect(status().isBadRequest())
                .andExpect(content().string("Puedes unir como máximo 20 archivos PDF por solicitud."));
        assertStorageIsEmpty();
    }

    @Test
    void failedCopiesAreRemovedAndInternalErrorsAreSanitized() throws Exception {
        var brokenUpload = new MockMultipartFile("file", "broken.pdf", "application/pdf", new byte[]{1}) {
            @Override
            public InputStream getInputStream() {
                return new InputStream() {
                    private boolean first = true;

                    @Override
                    public int read() throws IOException {
                        if (first) {
                            first = false;
                            return 1;
                        }
                        throw new IOException("private/internal/path");
                    }
                };
            }
        };
        mvc.perform(multipart("/api/pdf/page-count").file(brokenUpload))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string("Ocurrió un error interno al procesar la solicitud."));
        assertStorageIsEmpty();
    }

    @Test
    void overlappingUploadsAreIsolatedAndExcessWorkIsRejected() throws Exception {
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        byte[] valid = pdf("file", "same.pdf", 2).getBytes();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var success = executor.submit(() -> mvc.perform(multipart("/api/pdf/page-count")
                            .file(pausedUpload(valid, entered, release)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.pageCount").value(2)));
            var failure = executor.submit(() -> mvc.perform(multipart("/api/pdf/page-count")
                            .file(pausedUpload(new byte[]{1, 2, 3}, entered, release)))
                    .andExpect(status().isBadRequest()));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                try (var files = Files.list(uploadDirectory())) {
                    assertThat(files.toList()).hasSize(2);
                }
                mvc.perform(multipart("/api/pdf/page-count").file(pdf("file", "same.pdf", 1)))
                        .andExpect(status().isTooManyRequests())
                        .andExpect(header().string(HttpHeaders.RETRY_AFTER, "2"));
            } finally {
                release.countDown();
            }
            success.get(5, TimeUnit.SECONDS);
            failure.get(5, TimeUnit.SECONDS);
        }
        assertStorageIsEmpty();
        mvc.perform(multipart("/api/pdf/page-count").file(pdf("file", "same.pdf", 1)))
                .andExpect(status().isOk());
        assertStorageIsEmpty();
    }

    private MockMultipartFile pausedUpload(byte[] bytes, CountDownLatch entered, CountDownLatch release) {
        return new MockMultipartFile("file", "same.pdf", "application/pdf", bytes) {
            @Override
            public InputStream getInputStream() throws IOException {
                entered.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) {
                        throw new IOException("Timed out waiting for the other request");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException(exception);
                }
                return super.getInputStream();
            }
        };
    }

    @Test
    void reportsPageCountAndExtractsTheInclusiveRangeInOrder() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            for (int page = 1; page <= 8; page++) {
                document.addPage(new PDPage(new PDRectangle(300 + page, 400)));
            }
            document.save(output);
        }
        var upload = new MockMultipartFile("file", "documento.pdf", "application/pdf", output.toByteArray());

        mvc.perform(multipart("/api/pdf/page-count").file(upload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pageCount").value(8));
        assertStorageIsEmpty();

        byte[] result = mvc.perform(multipart("/api/pdf/extract").file(upload)
                        .param("startPage", "3").param("endPage", "7"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"paginas-3-7.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();

        try (PDDocument document = Loader.loadPDF(result)) {
            assertThat(document.getNumberOfPages()).isEqualTo(5);
            for (int index = 0; index < 5; index++) {
                assertThat(document.getPage(index).getMediaBox().getWidth()).isEqualTo(303f + index);
            }
        }
        assertStorageIsEmpty();
    }

    @Test
    void reordersAllPagesAccordingToTheRequestedPermutation() throws Exception {
        var output = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            for (int page = 1; page <= 3; page++) {
                document.addPage(new PDPage(new PDRectangle(300 + page, 400)));
            }
            document.save(output);
        }
        byte[] original = output.toByteArray();
        byte[] result = mvc.perform(multipart("/api/pdf/reorder")
                        .file(new MockMultipartFile("file", "source.pdf", "application/pdf", original))
                        .param("order", "3,1,2"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"pdf-reordenado.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();

        try (PDDocument document = Loader.loadPDF(result)) {
            assertThat(document.getNumberOfPages()).isEqualTo(3);
            assertThat(document.getPage(0).getMediaBox().getWidth()).isEqualTo(303f);
            assertThat(document.getPage(1).getMediaBox().getWidth()).isEqualTo(301f);
            assertThat(document.getPage(2).getMediaBox().getWidth()).isEqualTo(302f);
        }
        assertStorageIsEmpty();
    }

    @ParameterizedTest
    @CsvSource({"'1,2'", "'1,1,3'", "'1,2,4'", "'0,2,3'"})
    void rejectsInvalidPageOrders(String order) throws Exception {
        mvc.perform(multipart("/api/pdf/reorder").file(pdf("file", "source.pdf", 3))
                        .param("order", order))
                .andExpect(status().isBadRequest());
        assertStorageIsEmpty();
    }

    @Test
    void extractsASingleLastPage() throws Exception {
        byte[] result = mvc.perform(multipart("/api/pdf/extract").file(pdf("file", "source.pdf", 3))
                        .param("startPage", "3").param("endPage", "3"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(pageCount(result)).isEqualTo(1);
        assertStorageIsEmpty();
    }

    @Test
    void previewsOnlyRemainingPagesInTheRequestedGroup() throws Exception {
        var output = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            for (int page = 1; page <= 10; page++) {
                document.addPage(new PDPage(new PDRectangle(200 + page, 300)));
            }
            document.save(output);
        }
        var upload = new MockMultipartFile("file", "source.pdf", "application/pdf", output.toByteArray());

        mvc.perform(multipart("/api/pdf/page-previews").file(upload).param("startPage", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.images.length()").value(8));
        mvc.perform(multipart("/api/pdf/page-previews").file(upload).param("startPage", "9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.images.length()").value(2))
                .andExpect(jsonPath("$.images[0]").value(org.hamcrest.Matchers.startsWith(
                        Base64.getEncoder().encodeToString(new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10}))))
                .andExpect(jsonPath("$.images[1]").isString());
        mvc.perform(multipart("/api/pdf/page-previews").file(upload).param("startPage", "11"))
                .andExpect(status().isBadRequest());
        assertStorageIsEmpty();
    }

    @ParameterizedTest
    @CsvSource({"0, 2", "3, 2", "1, 4"})
    void rejectsInvalidExtractionRanges(String start, String end) throws Exception {
        mvc.perform(multipart("/api/pdf/extract").file(pdf("file", "source.pdf", 3))
                        .param("startPage", start).param("endPage", end))
                .andExpect(status().isBadRequest());
        assertStorageIsEmpty();
    }

    @Test
    void extractionRejectsInvalidPdf() throws Exception {
        var invalid = new MockMultipartFile("file", "invalid.pdf", "application/pdf", new byte[]{1, 2, 3});
        mvc.perform(multipart("/api/pdf/page-count").file(invalid)).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/pdf/extract").file(invalid)
                        .param("startPage", "1").param("endPage", "1"))
                .andExpect(status().isBadRequest());
        assertStorageIsEmpty();
    }

    @Test
    void previewReturnsPngOfFirstPageAndDeletesUpload() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage(new PDRectangle(640, 320)));
            document.addPage(new PDPage(new PDRectangle(320, 640)));
            document.save(output);
        }

        byte[] result = mvc.perform(multipart("/api/pdf/preview")
                        .file(new MockMultipartFile("file", "source.pdf", "application/pdf", output.toByteArray())))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(result).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(result));
        assertThat(image).isNotNull();
        assertThat(image.getWidth()).isEqualTo(320);
        assertThat(image.getHeight()).isEqualTo(160);
        assertStorageIsEmpty();
    }

    @Test
    void previewRejectsInvalidAndEmptyUploads() throws Exception {
        mvc.perform(multipart("/api/pdf/preview")
                        .file(new MockMultipartFile("file", "invalid.pdf", "application/pdf", new byte[]{1, 2, 3})))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/pdf/preview")
                        .file(new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0])))
                .andExpect(status().isBadRequest());

        assertStorageIsEmpty();
    }

    @Test
    void mergeDownloadsPdfAndDeletesTemporaryFiles() throws Exception {
        byte[] result = mvc.perform(multipart("/api/pdf/merge")
                        .file(pdf("files", "first.pdf", 1))
                        .file(pdf("files", "second.pdf", 2)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"pdf-unido.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(pageCount(result)).isEqualTo(3);
        assertStorageIsEmpty();
    }

    @Test
    void splitDownloadsZipAndDeletesTemporaryFiles() throws Exception {
        byte[] result = mvc.perform(multipart("/api/pdf/split")
                        .file(pdf("file", "source.pdf", 5))
                        .param("pagesPerFile", "2"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/zip"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"pdf-dividido.zip\""))
                .andReturn().getResponse().getContentAsByteArray();

        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(result))) {
            assertThat(zip.getNextEntry().getName()).isEqualTo("parte-1.pdf");
            assertThat(pageCount(zip.readAllBytes())).isEqualTo(2);
            assertThat(zip.getNextEntry().getName()).isEqualTo("parte-2.pdf");
            assertThat(pageCount(zip.readAllBytes())).isEqualTo(2);
            assertThat(zip.getNextEntry().getName()).isEqualTo("parte-3.pdf");
            assertThat(pageCount(zip.readAllBytes())).isEqualTo(1);
            assertThat(zip.getNextEntry()).isNull();
        }
        assertStorageIsEmpty();
    }

    @Test
    void splitRejectsInvalidPageCountAndDeletesUpload() throws Exception {
        mvc.perform(multipart("/api/pdf/split")
                        .file(pdf("file", "source.pdf", 1))
                        .param("pagesPerFile", "0"))
                .andExpect(status().isBadRequest());

        assertStorageIsEmpty();
    }

    private static MockMultipartFile pdf(String field, String filename, int pages) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument()) {
            for (int page = 0; page < pages; page++) {
                document.addPage(new PDPage());
            }
            document.save(output);
        }
        return new MockMultipartFile(field, filename, "application/pdf", output.toByteArray());
    }

    private static int pageCount(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getNumberOfPages();
        }
    }

    private static Path uploadDirectory() {
        return tempDir.resolve("uploads");
    }

    private static void assertStorageIsEmpty() throws IOException {
        try (var files = Files.list(uploadDirectory())) {
            assertThat(files).isEmpty();
        }
    }
}
