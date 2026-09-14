package com.example.pdf.Service;

import org.springframework.web.multipart.MultipartFile;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

public interface StorageService {

    void init();

    Path store(MultipartFile file);

    List<Path> storeAll(List<MultipartFile> files);

    Path load(String filename);

    void delete(Path filePath);

    void deleteAll();
}
