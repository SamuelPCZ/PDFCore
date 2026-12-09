package com.example.pdf.Controller;

import com.example.pdf.Exception.InvalidPdfException;
import com.example.pdf.Exception.StorageException;
import com.example.pdf.Service.PdfService;
import com.example.pdf.Service.StorageService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RestController
@RequestMapping("/api/pdf")
public class PdfController {

    private final PdfService pdfService;
    private final StorageService storageService;

    public PdfController(PdfService pdfService, StorageService storageService) {
        this.pdfService = pdfService;
        this.storageService = storageService;
    }

    @PostMapping(value = "/preview", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> previewPdf(@RequestParam("file") MultipartFile file) {
        Path sourcePath = storeNonEmptyPdf(file);
        try {
            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_PNG)
                    .body(pdfService.previewFirstPage(sourcePath));
        } finally {
            storageService.delete(sourcePath);
        }
    }

    @PostMapping("/page-count")
    public Map<String, Integer> countPages(@RequestParam("file") MultipartFile file) {
        Path sourcePath = storeNonEmptyPdf(file);
        try {
            return Map.of("pageCount", pdfService.countPages(sourcePath));
        } finally {
            storageService.delete(sourcePath);
        }
    }

    @PostMapping("/page-previews")
    public Map<String, List<String>> previewPages(
            @RequestParam("file") MultipartFile file, @RequestParam("startPage") int startPage) {
        Path sourcePath = storeNonEmptyPdf(file);
        try {
            return Map.of("images", pdfService.previewPages(sourcePath, startPage));
        } finally {
            storageService.delete(sourcePath);
        }
    }

    @PostMapping("/extract")
    public ResponseEntity<byte[]> extractPages(
            @RequestParam("file") MultipartFile file,
            @RequestParam("startPage") int startPage,
            @RequestParam("endPage") int endPage) {
        Path sourcePath = storeNonEmptyPdf(file);
        try {
            byte[] result = pdfService.extractPages(sourcePath, startPage, endPage);
            return download(result, "paginas-" + startPage + "-" + endPage + ".pdf", MediaType.APPLICATION_PDF);
        } finally {
            storageService.delete(sourcePath);
        }
    }

    private Path storeNonEmptyPdf(MultipartFile file) {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("Selecciona un PDF que no esté vacío.");
        }
        return storageService.store(file);
    }

    @PostMapping("/merge")
    public ResponseEntity<byte[]> mergePdfs(@RequestParam("files") List<MultipartFile> files) {
        if (files.size() < 2) {
            throw new IllegalArgumentException("Selecciona al menos 2 archivos PDF para unir.");
        }

        List<Path> sourcePaths = new ArrayList<>();
        Path mergedPath = null;
        try {
            for (MultipartFile file : files) {
                sourcePaths.add(storageService.store(file));
            }
            mergedPath = pdfService.mergePdfs(sourcePaths);
            return download(Files.readAllBytes(mergedPath), "pdf-unido.pdf", MediaType.APPLICATION_PDF);
        } catch (IOException e) {
            throw new StorageException("No se pudo leer el PDF resultante.", e);
        } finally {
            deleteFiles(sourcePaths);
            if (mergedPath != null) {
                storageService.delete(mergedPath);
            }
        }
    }

    @PostMapping("/split")
    public ResponseEntity<byte[]> splitPdf(
            @RequestParam("file") MultipartFile file,
            @RequestParam("pagesPerFile") int pagesPerFile) {
        Path sourcePath = storageService.store(file);
        List<Path> parts = List.of();
        try {
            parts = pdfService.splitPdf(sourcePath, pagesPerFile);
            return download(createZip(parts), "pdf-dividido.zip", MediaType.parseMediaType("application/zip"));
        } catch (IOException e) {
            throw new StorageException("No se pudo crear el archivo ZIP con los PDFs divididos.", e);
        } finally {
            storageService.delete(sourcePath);
            deleteFiles(parts);
        }
    }

    @ExceptionHandler({IllegalArgumentException.class, InvalidPdfException.class})
    public ResponseEntity<String> handleInvalidPdf(RuntimeException exception) {
        return ResponseEntity.badRequest().contentType(MediaType.TEXT_PLAIN).body(exception.getMessage());
    }

    private byte[] createZip(List<Path> paths) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            for (int i = 0; i < paths.size(); i++) {
                zip.putNextEntry(new ZipEntry("parte-" + (i + 1) + ".pdf"));
                Files.copy(paths.get(i), zip);
                zip.closeEntry();
            }
        }
        return output.toByteArray();
    }

    private ResponseEntity<byte[]> download(byte[] content, String filename, MediaType mediaType) {
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .body(content);
    }

    private void deleteFiles(List<Path> paths) {
        for (Path path : paths) {
            storageService.delete(path);
        }
    }
}
