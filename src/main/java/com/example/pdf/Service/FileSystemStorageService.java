package com.example.pdf.Service;

import com.example.pdf.Exception.StorageException;
import com.example.pdf.config.StorageProperties;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class FileSystemStorageService implements StorageService {

    private final Path rootLocation;

    @Autowired
    public FileSystemStorageService(StorageProperties properties) {
        if (properties.getLocation().trim().isEmpty()) {
            throw new StorageException("La ubicación de almacenamiento no puede estar vacía.");
        }
        this.rootLocation = Paths.get(properties.getLocation());
    }

    @Override
    @PostConstruct
    public void init() {
        try {
            Files.createDirectories(rootLocation);
        } catch (IOException e) {
            throw new StorageException("No se pudo inicializar el directorio de almacenamiento", e);
        }
    }

    @Override
    public Path store(MultipartFile file) {
        try {
            if (file.isEmpty()) {
                throw new StorageException("No se puede guardar un archivo vacío.");
            }

            // Sanitización del nombre para evitar Path Traversal
            String originalFilename = StringUtils.cleanPath(Objects.requireNonNull(file.getOriginalFilename()));

            if (originalFilename.contains("..")) {
                throw new StorageException(
                        "Nombre de archivo inválido con secuencia de ruta relativa: " + originalFilename);
            }

            // Asignar un prefijo único (UUID) para evitar colisiones entre peticiones
            // simultáneas
            String uniqueFilename = UUID.randomUUID() + "_" + originalFilename;
            Path destinationFile = this.rootLocation.resolve(Paths.get(uniqueFilename))
                    .normalize().toAbsolutePath();

            // Garantizar que la ruta resultante siga dentro del directorio raíz autorizado
            if (!destinationFile.getParent().equals(this.rootLocation.toAbsolutePath())) {
                throw new StorageException("No se permite almacenar archivos fuera del directorio configurado.");
            }

            try (InputStream inputStream = file.getInputStream()) {
                Files.copy(inputStream, destinationFile, StandardCopyOption.REPLACE_EXISTING);
            }

            return destinationFile;
        } catch (IOException e) {
            throw new StorageException("Error al guardar el archivo.", e);
        }
    }

    @Override
    public List<Path> storeAll(List<MultipartFile> files) {
        List<Path> storedFiles = new ArrayList<>();
        for (MultipartFile file : files) {
            storedFiles.add(store(file));
        }
        return storedFiles;
    }

    @Override
    public Path load(String filename) {
        return rootLocation.resolve(filename);
    }

    @Override
    public void delete(Path filePath) {
        try {
            Files.deleteIfExists(filePath);
        } catch (IOException e) {
            throw new StorageException("No se pudo borrar el archivo: " + filePath, e);
        }
    }

    @Override
    public void deleteAll() {
        // Método utilitario para limpiar la carpeta temporal en pruebas o al reiniciar
        try {
            if (Files.exists(rootLocation)) {
                try (Stream<Path> paths = Files.walk(rootLocation)) {
                    paths.sorted((a, b) -> b.compareTo(a)) // Elimina primero hijos y luego carpetas
                            .filter(path -> !path.equals(rootLocation))
                            .forEach(path -> {
                                try {
                                    Files.delete(path);
                                } catch (IOException ignored) {
                                }
                            });
                }
            }
        } catch (IOException e) {
            throw new StorageException("No se pudo limpiar el almacenamiento temporal", e);
        }
    }
}
