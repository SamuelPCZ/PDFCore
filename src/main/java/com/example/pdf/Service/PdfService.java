package com.example.pdf.Service;

import java.nio.file.Path;
import java.util.List;

public interface PdfService {

    byte[] previewFirstPage(Path sourcePath);

    int countPages(Path sourcePath);

    List<String> previewPages(Path sourcePath, int startPage);

    byte[] extractPages(Path sourcePath, int startPage, int endPage);

    byte[] reorderPages(Path sourcePath, List<Integer> order);

    /**
     * Une una lista de archivos PDF en un solo archivo resultante.
     *
     * @param sourcePaths Lista de rutas de los PDFs a unir.
     * @return Path del archivo PDF resultante.
     */
    Path mergePdfs(List<Path> sourcePaths);

    /**
     * Divide un PDF en archivos de hasta el número indicado de páginas.
     *
     * @param sourcePath Ruta del PDF que se dividirá.
     * @param pagesPerFile Número máximo de páginas por archivo resultante.
     * @return Rutas de los archivos PDF resultantes.
     */
    List<Path> splitPdf(Path sourcePath, int pagesPerFile);
}
