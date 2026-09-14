package com.example.pdf.Service;

import com.example.pdf.Exception.StorageException;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

@Service
public class PdfServiceImpl implements PdfService {

    private final StorageService storageService;

    public PdfServiceImpl(StorageService storageService) {
        this.storageService = storageService;
    }

    @Override
    public Path mergePdfs(List<Path> sourcePaths) {
        if (sourcePaths == null || sourcePaths.size() < 2) {
            throw new IllegalArgumentException(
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
            pdfMerger.mergeDocuments(null);

            return outputPath;
        } catch (IOException e) {
            // Si ocurre un error, intentamos limpiar el archivo de salida a medio generar
            storageService.delete(outputPath);
            throw new StorageException("Error al intentar unir los archivos PDF.", e);
        }
    }
}
