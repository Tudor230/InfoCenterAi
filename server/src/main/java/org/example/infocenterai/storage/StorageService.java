package org.example.infocenterai.storage;

import org.example.infocenterai.drive.dto.DriveFileResponse;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface StorageService {

    String store(MultipartFile file, String folder);

    List<DriveFileResponse> list(String folder);

    StoredFile load(String fileId);
}
