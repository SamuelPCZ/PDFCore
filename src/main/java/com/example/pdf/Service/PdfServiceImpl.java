package com.example.pdf.Service;

import com.example.pdf.Exception.StorageException;
import com.example.pdf.Exception.InvalidPdfException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import com.example.pdf.Exception.PdfRequestException;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Service
public class PdfServiceImpl implements PdfService {

    private final StorageService storageService;

    public PdfServiceImpl(StorageService storageService) {
        this.storageService = storageService;
    }

    @Override
    public int countPages(Path sourcePath) {
        try (PDDocument source = loadSource(sourcePath)) {
            return requirePageCount(source);
        } catch (IOException e) {
            throw new StorageException("No se pudo cerrar el PDF.", e);
        }
    }

    @Override
    public Path extractPages(Path sourcePath, int startPage, int endPage) {
        if (startPage < 1 || endPage < startPage) {
            throw new PdfRequestException("Indica un rango de páginas válido en orden ascendente.");
        }

        Path output = storageService.load("extracted_" + UUID.randomUUID() + ".pdf");
        try (PDDocument source = loadSource(sourcePath);
             PDDocument result = new PDDocument(IOUtils.createTempFileOnlyStreamCache())) {
            int pageCount = requirePageCount(source);
            if (endPage > pageCount) {
                throw new PdfRequestException("La página final supera las " + pageCount + " páginas del PDF.");
            }

            for (int index = startPage - 1; index < endPage; index++) {
                var page = source.getPage(index);
                var imported = result.importPage(page);
                imported.setResources(page.getResources());
            }

            result.save(output.toFile());
            return output;
        } catch (IOException e) {
            var failure = new InvalidPdfException("No se pudieron extraer las páginas del PDF.", e);
            deleteAfterFailure(output, failure);
            throw failure;
        } catch (RuntimeException e) {
            deleteAfterFailure(output, e);
            throw e;
        }
    }

    @Override
    public Path reorderPages(Path sourcePath, List<Integer> order) {
        Path output = storageService.load("reordered_" + UUID.randomUUID() + ".pdf");
        try (PDDocument source = loadSource(sourcePath)) {
            int count = requirePageCount(source);
            if (order.size() != count) {
                throw new PdfRequestException("El orden debe incluir todas las páginas del PDF.");
            }
            boolean[] seen = new boolean[count];
            for (Integer number : order) {
                if (number == null || number < 1 || number > count || seen[number - 1]) {
                    throw new PdfRequestException("Cada página debe aparecer exactamente una vez.");
                }
                seen[number - 1] = true;
            }

            var tree = source.getPages();
            List<PDPage> original = new ArrayList<>(count);
            for (PDPage page : tree) {
                // Preserve inherited attributes before moving pages to the root.
                page.setMediaBox(page.getMediaBox());
                page.setCropBox(page.getCropBox());
                page.setRotation(page.getRotation());
                page.setResources(page.getResources());
                original.add(page);
            }
            for (int index = count - 1; index >= 0; index--) {
                tree.remove(original.get(index));
            }
            for (int number : order) {
                tree.add(original.get(number - 1));
            }

            source.save(output.toFile());
            return output;
        } catch (IOException e) {
            var failure = new InvalidPdfException("No se pudo reordenar el PDF.", e);
            deleteAfterFailure(output, failure);
            throw failure;
        } catch (RuntimeException e) {
            deleteAfterFailure(output, e);
            throw e;
        }
    }

    private PDDocument loadSource(Path sourcePath) {
        try {
            return Loader.loadPDF(sourcePath.toFile());
        } catch (IOException e) {
            throw new InvalidPdfException("No se pudo abrir el PDF. Verifica que sea válido y se pueda abrir sin contraseña.", e);
        }
    }

    private int requirePageCount(PDDocument document) {
        int pageCount = document.getNumberOfPages();
        if (pageCount == 0) {
            throw new InvalidPdfException("El PDF no contiene páginas.");
        }
        return pageCount;
    }

    @Override
    public byte[] previewFirstPage(Path sourcePath) {
        try (PDDocument document = Loader.loadPDF(sourcePath.toFile())) {
            requirePageCount(document);
            PDFRenderer renderer = new PDFRenderer(document);
            renderer.setSubsamplingAllowed(true);
            return renderPage(document, renderer, 0);
        } catch (IOException e) {
            throw new InvalidPdfException("No se pudo generar la vista previa. Verifica que el PDF sea válido.", e);
        }
    }

    @Override
    public List<String> previewPages(Path sourcePath, int startPage) {
        try (PDDocument document = loadSource(sourcePath)) {
            int total = requirePageCount(document);
            if (startPage < 1 || startPage > total) {
                throw new PdfRequestException("La página inicial está fuera del documento.");
            }
            var renderer = new PDFRenderer(document);
            renderer.setSubsamplingAllowed(true);
            int startIndex = startPage - 1;
            int endIndex = startIndex + Math.min(8, total - startIndex);
            List<String> images = new ArrayList<>(endIndex - startIndex);
            for (int index = startIndex; index < endIndex; index++) {
                images.add(Base64.getEncoder().encodeToString(renderPage(document, renderer, index)));
            }
            return images;
        } catch (IOException e) {
            throw new InvalidPdfException("No se pudieron generar las miniaturas del PDF.", e);
        }
    }

    private byte[] renderPage(PDDocument document, PDFRenderer renderer, int index) throws IOException {
        PDRectangle bounds = document.getPage(index).getCropBox();
        float longestSide = Math.max(bounds.getWidth(), bounds.getHeight());
        if (!Float.isFinite(longestSide) || bounds.getWidth() <= 0 || bounds.getHeight() <= 0) {
            throw new InvalidPdfException("La página " + (index + 1) + " tiene dimensiones inválidas.");
        }
        BufferedImage thumbnail = renderer.renderImage(index, Math.min(1f, 320f / longestSide));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(thumbnail, "png", output)) {
                throw new StorageException("No hay un codificador PNG disponible.");
            }
            return output.toByteArray();
        } catch (IOException e) {
            throw new StorageException("No se pudo generar la imagen PNG.", e);
        }
    }

    @Override
    public Path mergePdfs(List<Path> sourcePaths) {
        if (sourcePaths == null || sourcePaths.size() < 2) {
            throw new PdfRequestException(
                    "Se requieren al menos 2 archivos PDF para realizar el proceso de unión.");
        }

        // Definir la ruta del archivo de salida
        String mergedFileName = "merged_" + UUID.randomUUID() + ".pdf";
        Path outputPath = storageService.load(mergedFileName);

        PDFMergerUtility pdfMerger = new PDFMergerUtility();
        pdfMerger.setDestinationFileName(outputPath.toString());

        try {
            // Agregar los archivos fuente al unificador
            for (Path path : sourcePaths) {
                if (!Files.exists(path)) {
                    throw new StorageException("El archivo fuente no existe: " + path.getFileName());
                }
                pdfMerger.addSource(path.toFile());
            }

            // Ejecutar la unión de los documentos
            pdfMerger.mergeDocuments(IOUtils.createTempFileOnlyStreamCache());

            return outputPath;
        } catch (IOException e) {
            InvalidPdfException exception = new InvalidPdfException(
                    "No se pudieron unir los archivos. Verifica que todos sean PDFs válidos.", e);
            deleteAfterFailure(outputPath, exception);
            throw exception;
        } catch (RuntimeException e) {
            deleteAfterFailure(outputPath, e);
            throw e;
        }
    }

    @Override
    public List<Path> splitPdf(Path sourcePath, int pagesPerFile) {
        if (pagesPerFile < 1) {
            throw new PdfRequestException("El número de páginas por archivo debe ser mayor que cero.");
        }

        List<Path> outputPaths = new ArrayList<>();
        try (PDDocument source = Loader.loadPDF(sourcePath.toFile())) {
            int totalPages = source.getNumberOfPages();
            if (totalPages == 0) {
                throw new InvalidPdfException("El PDF no contiene páginas.");
            }

            for (int firstPage = 0; firstPage < totalPages;) {
                int lastPage = firstPage + Math.min(pagesPerFile, totalPages - firstPage);
                Path outputPath = storageService.load(
                        "split_" + UUID.randomUUID() + "_part_" + (outputPaths.size() + 1) + ".pdf");
                outputPaths.add(outputPath);

                try (PDDocument part = new PDDocument(IOUtils.createTempFileOnlyStreamCache())) {
                    for (int page = firstPage; page < lastPage; page++) {
                        part.importPage(source.getPage(page));
                    }
                    part.save(outputPath.toFile());
                }
                firstPage = lastPage;
            }

            return outputPaths;
        } catch (IOException e) {
            InvalidPdfException exception = new InvalidPdfException(
                    "No se pudo dividir el archivo. Verifica que sea un PDF válido.", e);
            deleteAfterFailure(outputPaths, exception);
            throw exception;
        } catch (RuntimeException e) {
            deleteAfterFailure(outputPaths, e);
            throw e;
        }
    }

    private void deleteAfterFailure(Path path, RuntimeException exception) {
        try {
            storageService.delete(path);
        } catch (RuntimeException cleanupException) {
            exception.addSuppressed(cleanupException);
        }
    }

    private void deleteAfterFailure(List<Path> paths, RuntimeException exception) {
        for (Path path : paths) {
            try {
                storageService.delete(path);
            } catch (RuntimeException cleanupException) {
                exception.addSuppressed(cleanupException);
            }
        }
    }
}
