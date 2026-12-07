package org.example.infocenterai.storage;

import jakarta.annotation.PostConstruct;
import org.example.infocenterai.drive.dto.DriveFileResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class LocalStorageService implements StorageService {

    private static final Set<String> ALLOWED_FOLDERS = Set.of("knowledge-base", "requests");

    private final Path root;

    public LocalStorageService(@Value("${app.storage.root:./storage}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    @PostConstruct
    void createFolders() throws IOException {
        for (String folder : ALLOWED_FOLDERS) {
            Files.createDirectories(folderPath(folder));
        }
    }

    @Override
    public String store(MultipartFile file, String folder) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("File is empty");
        }
        Path targetDir = folderPath(folder);
        String fileName = safeFileName(file.getOriginalFilename());
        Path target = targetDir.resolve(fileName).normalize();
        if (Files.exists(target)) {
            target = targetDir.resolve(UUID.randomUUID().toString().substring(0, 8) + "-" + fileName).normalize();
        }
        try {
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("Could not store file", e);
        }
        return encodeId(relativePath(target));
    }

    @Override
    public List<DriveFileResponse> list(String folder) {
        Path dir = folderPath(folder);
        try (Stream<Path> files = Files.list(dir)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(path -> !path.getFileName().toString().startsWith("."))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .map(this::toResponse)
                    .toList();
        } catch (IOException e) {
            throw new IllegalStateException("Could not list folder", e);
        }
    }

    @Override
    public StoredFile load(String fileId) {
        Path path = root.resolve(decodeId(fileId)).normalize();
        if (!path.startsWith(root) || !Files.isRegularFile(path)) {
            throw new IllegalArgumentException("File not found");
        }
        return new StoredFile(path, path.getFileName().toString(), contentType(path), size(path));
    }

    private DriveFileResponse toResponse(Path path) {
        String id = encodeId(relativePath(path));
        return new DriveFileResponse(
                id,
                path.getFileName().toString(),
                size(path),
                LocalDateTime.ofInstant(lastModified(path), ZoneId.systemDefault()),
                "/api/drive/download/" + id
        );
    }

    private Path folderPath(String folder) {
        if (folder == null || !ALLOWED_FOLDERS.contains(folder)) {
            throw new IllegalArgumentException("Unknown storage folder");
        }
        Path dir = root.resolve(folder).normalize();
        if (!dir.startsWith(root)) {
            throw new IllegalArgumentException("Invalid storage folder");
        }
        return dir;
    }

    private String relativePath(Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    private static String safeFileName(String original) {
        String name = original == null ? "" : original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[^A-Za-z0-9._ -]", "_").trim();
        if (name.isBlank() || name.equals(".") || name.equals("..")) {
            return "document.pdf";
        }
        return name;
    }

    private static String encodeId(String relative) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(relative.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeId(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Missing file id");
        }
        try {
            return new String(Base64.getUrlDecoder().decode(id), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid file id", e);
        }
    }

    private static long size(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return 0L;
        }
    }

    private static Instant lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toInstant();
        } catch (IOException e) {
            return Instant.now();
        }
    }

    private static String contentType(Path path) {
        try {
            String type = Files.probeContentType(path);
            return type == null ? "application/pdf" : type;
        } catch (IOException e) {
            return "application/pdf";
        }
    }
}
