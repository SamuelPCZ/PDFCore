package com.example.pdf.Service;

import java.nio.file.Path;
import java.util.List;

public interface PdfService {

    /**
     * Une una lista de archivos PDF en un solo archivo resultante.
     *
     * @param sourcePaths Lista de rutas de los PDFs a unir.
     * @return Path del archivo PDF resultante.
     */
    Path mergePdfs(List<Path> sourcePaths);
}