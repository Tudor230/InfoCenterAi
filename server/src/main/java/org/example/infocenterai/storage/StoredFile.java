package org.example.infocenterai.storage;

import java.nio.file.Path;

public record StoredFile(Path path, String fileName, String contentType, long size) {
}
