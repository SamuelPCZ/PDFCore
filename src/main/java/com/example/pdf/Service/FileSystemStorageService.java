package com.example.pdf.Service;

import com.example.pdf.Exception.StorageException;
import com.example.pdf.config.StorageProperties;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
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
        if (file.isEmpty()) {
            throw new StorageException("No se puede guardar un archivo vacío.");
        }

        Path destination = null;
        try {
            destination = Files.createTempFile(rootLocation, "pdf-", ".upload");
            try (InputStream input = file.getInputStream();
                 var output = Files.newOutputStream(destination)) {
                input.transferTo(output);
            }
            return destination;
        } catch (IOException | RuntimeException exception) {
            if (destination != null) {
                deleteAfterFailedStore(destination, exception);
            }
            throw new StorageException("Error al guardar el archivo.", exception);
        }
    }

    @Override
    public List<Path> storeAll(List<MultipartFile> files) {
        List<Path> storedFiles = new ArrayList<>();
        try {
            for (MultipartFile file : files) {
                storedFiles.add(store(file));
            }
            return storedFiles;
        } catch (RuntimeException exception) {
            for (Path path : storedFiles) {
                deleteAfterFailedStore(path, exception);
            }
            throw exception;
        }
    }

    private void deleteAfterFailedStore(Path path, Exception exception) {
        try {
            delete(path);
        } catch (RuntimeException cleanupError) {
            exception.addSuppressed(cleanupError);
        }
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
