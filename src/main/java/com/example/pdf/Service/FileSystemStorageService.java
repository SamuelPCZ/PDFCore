package com.example.pdf.Service;

import com.example.pdf.Exception.StorageException;
import com.example.pdf.config.StorageProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class FileSystemStorageService implements StorageService, AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(FileSystemStorageService.class);
    private static final String UUID_PATTERN = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final Pattern OWNED_FILES = Pattern.compile(
            "pdf-[0-9]+\\.upload|(?:merged|extracted|reordered)_" + UUID_PATTERN
                    + "\\.pdf|split_" + UUID_PATTERN + "_part_[0-9]+\\.pdf|archive_" + UUID_PATTERN + "\\.zip");

    private final Path rootLocation;
    private final Duration orphanMaxAge;
    private final Set<Path> active = new HashSet<>();
    private FileChannel ownership;

    public FileSystemStorageService(StorageProperties properties,
                                    @Value("${storage.orphan-max-age:PT0S}") Duration orphanMaxAge) {
        if (properties.getLocation().trim().isEmpty()) {
            throw new StorageException("La ubicación de almacenamiento no puede estar vacía.");
        }
        if (orphanMaxAge.isNegative()) {
            throw new IllegalArgumentException("storage.orphan-max-age debe ser mayor o igual a cero.");
        }
        this.rootLocation = Path.of(properties.getLocation()).toAbsolutePath().normalize();
        this.orphanMaxAge = orphanMaxAge;
    }

    @Override
    @PostConstruct
    public void init() {
        try {
            Files.createDirectories(rootLocation);
            if (!orphanMaxAge.isZero()) {
                ownership = FileChannel.open(rootLocation.resolve(".pdfcore.lock"),
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                if (ownership.tryLock() == null) {
                    throw new IOException("El directorio temporal ya está en uso.");
                }
                sweepOrphans();
            }
        } catch (IOException | OverlappingFileLockException e) {
            close();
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
            destination = createUpload();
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

    private synchronized Path createUpload() throws IOException {
        Path path = Files.createTempFile(rootLocation, "pdf-", ".upload");
        active.add(path);
        return path;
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
    public synchronized Path load(String filename) {
        if (!OWNED_FILES.matcher(filename).matches()) {
            throw new StorageException("Nombre de archivo temporal inválido.");
        }
        Path path = rootLocation.resolve(filename);
        active.add(path);
        return path;
    }

    @Override
    public synchronized void delete(Path filePath) {
        try {
            Files.deleteIfExists(filePath);
        } catch (IOException e) {
            throw new StorageException("No se pudo borrar el archivo: " + filePath, e);
        } finally {
            active.remove(filePath);
        }
    }

    @Scheduled(fixedDelayString = "${storage.cleanup-interval:PT15M}",
            initialDelayString = "${storage.cleanup-interval:PT15M}")
    public synchronized void sweepOrphans() {
        if (ownership == null) {
            return;
        }
        Instant cutoff = Instant.now().minus(orphanMaxAge);
        try (var files = Files.newDirectoryStream(rootLocation)) {
            for (Path path : files) {
                if (!active.contains(path) && OWNED_FILES.matcher(path.getFileName().toString()).matches()) {
                    deleteIfExpired(path, cutoff);
                }
            }
        } catch (IOException e) {
            log.warn("No se pudo revisar el directorio temporal", e);
        }
    }

    private void deleteIfExpired(Path path, Instant cutoff) {
        try {
            if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                    && Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toInstant().isBefore(cutoff)) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            log.warn("No se pudo eliminar un temporal huérfano", e);
        }
    }

    @PreDestroy
    @Override
    public synchronized void close() {
        if (ownership != null) {
            try {
                ownership.close();
            } catch (IOException e) {
                log.warn("No se pudo liberar el bloqueo del directorio temporal", e);
            } finally {
                ownership = null;
            }
        }
    }
}
