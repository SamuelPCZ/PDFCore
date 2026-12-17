package com.example.pdf.Controller;

import com.example.pdf.Exception.PdfRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import com.example.pdf.Exception.StorageException;
import com.example.pdf.Service.PdfService;
import com.example.pdf.Service.StorageService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.MultipartConfigElement;
import org.springframework.http.ContentDisposition;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RestController
@RequestMapping("/api/pdf")
public class PdfController {

    private static final Logger log = LoggerFactory.getLogger(PdfController.class);

    private final int maxMergeFiles;
    private final MultipartConfigElement multipartConfig;
    private final PdfService pdfService;
    private final StorageService storageService;

    public PdfController(PdfService pdfService, StorageService storageService, MultipartConfigElement multipartConfig,
                         @Value("${pdf.merge.max-files:20}") int maxMergeFiles) {
        if (maxMergeFiles < 2) {
            throw new IllegalArgumentException("pdf.merge.max-files debe ser al menos 2.");
        }
        this.maxMergeFiles = maxMergeFiles;
        this.multipartConfig = multipartConfig;
        this.pdfService = pdfService;
        this.storageService = storageService;
    }

    @GetMapping("/limits")
    public ResponseEntity<Map<String, Long>> limits() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of(
                        "maxFileBytes", multipartConfig.getMaxFileSize(),
                        "maxRequestBytes", multipartConfig.getMaxRequestSize(),
                        "maxMergeFiles", (long) maxMergeFiles));
    }

    @PostMapping(value = "/preview", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> previewPdf(@RequestParam("file") MultipartFile file) {
        Path sourcePath = storeNonEmptyPdf(file);
        try {
            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_PNG)
                    .body(pdfService.previewFirstPage(sourcePath));
        } finally {
            deleteTemporary(sourcePath);
        }
    }

    @PostMapping("/page-count")
    public Map<String, Integer> countPages(@RequestParam("file") MultipartFile file) {
        Path sourcePath = storeNonEmptyPdf(file);
        try {
            return Map.of("pageCount", pdfService.countPages(sourcePath));
        } finally {
            deleteTemporary(sourcePath);
        }
    }

    @PostMapping("/page-previews")
    public Map<String, List<String>> previewPages(
            @RequestParam("file") MultipartFile file, @RequestParam("startPage") int startPage) {
        Path sourcePath = storeNonEmptyPdf(file);
        try {
            return Map.of("images", pdfService.previewPages(sourcePath, startPage));
        } finally {
            deleteTemporary(sourcePath);
        }
    }

    @PostMapping("/extract")
    public void extractPages(
            @RequestParam("file") MultipartFile file,
            @RequestParam("startPage") int startPage,
            @RequestParam("endPage") int endPage, HttpServletResponse response) {
        Path sourcePath = storeNonEmptyPdf(file);
        try {
            Path result = pdfService.extractPages(sourcePath, startPage, endPage);
            downloadAndDelete(result, "paginas-" + startPage + "-" + endPage + ".pdf", MediaType.APPLICATION_PDF, response);
        } finally {
            deleteTemporary(sourcePath);
        }
    }

    @PostMapping("/reorder")
    public void reorderPages(@RequestParam("file") MultipartFile file, @RequestParam("order") List<Integer> order,
                             HttpServletResponse response) {
        Path sourcePath = storeNonEmptyPdf(file);
        try {
            downloadAndDelete(pdfService.reorderPages(sourcePath, order), "pdf-reordenado.pdf", MediaType.APPLICATION_PDF, response);
        } finally {
            deleteTemporary(sourcePath);
        }
    }

    private Path storeNonEmptyPdf(MultipartFile file) {
        if (file.isEmpty()) {
            throw new PdfRequestException("Selecciona un PDF que no esté vacío.");
        }
        return storageService.store(file);
    }

    @PostMapping("/merge")
    public void mergePdfs(@RequestParam("files") List<MultipartFile> files, HttpServletResponse response) {
        if (files.size() < 2) {
            throw new PdfRequestException("Selecciona al menos 2 archivos PDF para unir.");
        }

        if (files.size() > maxMergeFiles) {
            throw new PdfRequestException("Puedes unir como m\u00e1ximo " + maxMergeFiles + " archivos PDF por solicitud.");
        }

        List<Path> sourcePaths = new ArrayList<>();
        try {
            for (MultipartFile file : files) {
                sourcePaths.add(storeNonEmptyPdf(file));
            }
            downloadAndDelete(pdfService.mergePdfs(sourcePaths), "pdf-unido.pdf", MediaType.APPLICATION_PDF, response);
        } finally {
            deleteFiles(sourcePaths);
        }
    }

    @PostMapping("/split")
    public void splitPdf(
            @RequestParam("file") MultipartFile file,
            @RequestParam("pagesPerFile") int pagesPerFile, HttpServletResponse response) {
        Path sourcePath = storeNonEmptyPdf(file);
        List<Path> parts = List.of();
        Path archive = null;
        try {
            parts = pdfService.splitPdf(sourcePath, pagesPerFile);
            archive = storageService.load("archive_" + UUID.randomUUID() + ".zip");
            createZip(parts, archive);
            writeDownload(archive, "pdf-dividido.zip", MediaType.parseMediaType("application/zip"), response);
        } catch (IOException e) {
            throw new StorageException("No se pudo crear el archivo ZIP con los PDFs divididos.", e);
        } finally {
            deleteTemporary(sourcePath);
            deleteFiles(parts);
            if (archive != null) {
                deleteTemporary(archive);
            }
        }
    }

    private void createZip(List<Path> paths, Path archive) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (int i = 0; i < paths.size(); i++) {
                zip.putNextEntry(new ZipEntry("parte-" + (i + 1) + ".pdf"));
                Files.copy(paths.get(i), zip);
                zip.closeEntry();
            }
        }
    }

    private void downloadAndDelete(Path file, String filename, MediaType mediaType, HttpServletResponse response) {
        try {
            writeDownload(file, filename, mediaType, response);
        } finally {
            deleteTemporary(file);
        }
    }

    private void writeDownload(Path file, String filename, MediaType mediaType, HttpServletResponse response) {
        try {
            response.setContentLengthLong(Files.size(file));
            response.setContentType(mediaType.toString());
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename(filename).build().toString());
            Files.copy(file, response.getOutputStream());
        } catch (IOException e) {
            if (response.isCommitted()) {
                log.warn("Se interrumpió una descarga de PDFCore", e);
                return;
            }
            response.reset();
            throw new StorageException("No se pudo enviar el archivo resultante.", e);
        }
    }

    private void deleteFiles(List<Path> paths) {
        for (Path path : paths) {
            deleteTemporary(path);
        }
    }
    private void deleteTemporary(Path path) {
        try {
            storageService.delete(path);
        } catch (RuntimeException exception) {
            log.error("No se pudo eliminar un archivo temporal", exception);
        }
    }
}
