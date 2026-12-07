package org.example.infocenterai.drive;

import jakarta.servlet.http.HttpServletResponse;
import org.example.infocenterai.drive.dto.DriveFileResponse;
import org.example.infocenterai.request.Request;
import org.example.infocenterai.request.RequestRepository;
import org.example.infocenterai.storage.StorageService;
import org.example.infocenterai.storage.StoredFile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

@RestController
@RequestMapping("/api/drive")
public class DriveController {

    private final StorageService storageService;
    private final RequestRepository requestRepository;

    public DriveController(StorageService storageService, RequestRepository requestRepository) {
        this.storageService = storageService;
        this.requestRepository = requestRepository;
    }

    @PostMapping("/upload")
    public ResponseEntity<String> uploadFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "folderId", required = false) String folderId,
            @RequestParam(value = "requestId", required = false) Long requestId
    ) {
        try {
            String fileId = storageService.store(file, folderId);

            if (requestId != null) {
                Request request = requestRepository.findById(requestId)
                        .orElseThrow(() -> new RuntimeException("Request not found with id: " + requestId));
                request.setDriveFileId(fileId);
                requestRepository.save(request);
            }

            return ResponseEntity.ok("File uploaded successfully. File ID: " + fileId);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Error uploading file: " + e.getMessage());
        }
    }

    @GetMapping("/download/{fileId}")
    public void downloadFile(@PathVariable String fileId, HttpServletResponse response) throws IOException {
        try {
            StoredFile file = storageService.load(fileId);
            response.setContentType(file.contentType());
            response.setHeader("Content-Disposition", "attachment; filename=\"" + file.fileName() + "\"");
            Files.copy(file.path(), response.getOutputStream());
        } catch (IllegalArgumentException e) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
        }
    }

    @GetMapping("/list")
    public ResponseEntity<List<DriveFileResponse>> listFiles(@RequestParam("folderId") String folderId) {
        try {
            return ResponseEntity.ok(storageService.list(folderId));
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
}
