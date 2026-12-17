package com.example.pdf.config;

import com.example.pdf.Service.FileSystemStorageService;
import com.example.pdf.Exception.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileSystemStorageCleanupTests {
    @TempDir
    Path directory;

    @Test
    void removesOldOrphansAndKeepsActiveRecentAndUnrelatedFiles() throws Exception {
        var storage = storage();
        Path orphan = writeOld(directory.resolve("merged_" + UUID.randomUUID() + ".pdf"));
        storage.init();
        try {
            assertThat(orphan).doesNotExist();
            Path input = storage.store(new MockMultipartFile("file", new byte[]{1}));
            Files.setLastModifiedTime(input, twoHoursAgo());
            Path output = writeOld(storage.load("archive_" + UUID.randomUUID() + ".zip"));
            Path laterOrphan = writeOld(directory.resolve("pdf-123.upload"));
            Path unrelated = writeOld(directory.resolve("other.pdf"));
            Path recent = Files.writeString(directory.resolve("pdf-456.upload"), "recent");

            storage.sweepOrphans();

            assertThat(input).exists();
            assertThat(output).exists();
            assertThat(unrelated).exists();
            assertThat(recent).exists();
            assertThat(laterOrphan).doesNotExist();
            storage.delete(input);
            storage.delete(output);
            assertThat(input).doesNotExist();
            assertThat(output).doesNotExist();
        } finally {
            storage.close();
        }
    }

    @Test
    void preventsTwoCleanupEnabledInstancesFromSharingTheDirectory() {
        var storage = storage();
        storage.init();
        try {
            assertThatThrownBy(() -> storage().init()).isInstanceOf(StorageException.class);
        } finally {
            storage.close();
        }
    }

    private FileSystemStorageService storage() {
        var properties = new StorageProperties();
        properties.setLocation(directory.toString());
        return new FileSystemStorageService(properties, Duration.ofHours(1));
    }

    private Path writeOld(Path path) throws Exception {
        Files.writeString(path, "temporary content");
        return Files.setLastModifiedTime(path, twoHoursAgo());
    }

    private FileTime twoHoursAgo() {
        return FileTime.from(Instant.now().minus(Duration.ofHours(2)));
    }
}
