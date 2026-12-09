package com.example.pdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.example.pdf.Service.PdfServiceImpl;
import com.example.pdf.Service.StorageService;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PdfServiceImplTest {

    @TempDir
    Path tempDir;

    private StorageService storageService;
    private PdfServiceImpl pdfService;

    @BeforeEach
    void setUp() {
        storageService = mock(StorageService.class);
        pdfService = new PdfServiceImpl(storageService);
    }

    @Test
    void mergePdfs_DeberiaUnirTresPdfsExitosamente() throws IOException {

        // Arrange
        Path pdf1 = createDummyPdf("file1.pdf", 1);
        Path pdf2 = createDummyPdf("file2.pdf", 1);
        Path pdf3 = createDummyPdf("file3.pdf", 1);

        Path outputTarget = tempDir.resolve("merged_result.pdf");

        when(storageService.load(anyString()))
                .thenReturn(outputTarget);

        // Act
        Path result = pdfService.mergePdfs(List.of(pdf1, pdf2, pdf3));

        // Assert
        assertNotNull(result);
        assertTrue(result.toFile().exists());

        try (PDDocument mergedDoc = Loader.loadPDF(result.toFile())) {
            assertEquals(3, mergedDoc.getNumberOfPages());
        }
    }

    @Test
    void splitPdf_DeberiaCrearArchivosConElNumeroDePaginasIndicado() throws IOException {
        Path source = createDummyPdf("source.pdf", 5);
        when(storageService.load(anyString()))
                .thenAnswer(invocation -> tempDir.resolve(invocation.getArgument(0, String.class)));

        List<Path> parts = pdfService.splitPdf(source, 2);

        assertEquals(3, parts.size());
        assertEquals(List.of(2, 2, 1), parts.stream().map(this::pageCount).toList());
    }

    @Test
    void splitPdf_DeberiaRechazarUnNumeroDePaginasInvalido() {
        assertThrows(IllegalArgumentException.class, () -> pdfService.splitPdf(tempDir.resolve("source.pdf"), 0));
    }

    private int pageCount(Path path) {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            return document.getNumberOfPages();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private Path createDummyPdf(String filename, int pageCount)
            throws IOException {

        Path filePath = tempDir.resolve(filename);

        try (PDDocument doc = new PDDocument()) {

            for (int i = 0; i < pageCount; i++) {
                doc.addPage(new PDPage());
            }

            doc.save(filePath.toFile());
        }

        return filePath;
    }
}