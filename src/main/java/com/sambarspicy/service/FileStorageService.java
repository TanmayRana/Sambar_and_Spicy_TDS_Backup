package com.sambarspicy.service;

import com.sambarspicy.config.ImageKitProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class FileStorageService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".webp");
    private static final Pattern MANAGED_IMAGE = Pattern.compile("(?:cat|dish)-[0-9]+-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(?:jpg|jpeg|png|webp)");

    private final ImageKitProperties imageKitProperties;
    private final ImageKitClient imageKitClient;

    public FileStorageService(ImageKitProperties imageKitProperties, ImageKitClient imageKitClient) {
        this.imageKitProperties = imageKitProperties;
        this.imageKitClient = imageKitClient;
    }

   public String storeFile(MultipartFile file, String prefix) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Cannot upload empty file");
        }

        String originalFilename = StringUtils.cleanPath(file.getOriginalFilename() != null ? file.getOriginalFilename() : "image.jpg");
        String extension = "";
        int dotIdx = originalFilename.lastIndexOf('.');
        if (dotIdx >= 0) {
            extension = originalFilename.substring(dotIdx).toLowerCase();
        }

        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("Invalid file extension. Allowed: " + ALLOWED_EXTENSIONS);
        }

        if (file.getSize() >= 100_000) {
            throw new IllegalArgumentException("Stored image must be less than 100 KB");
        }

        try (InputStream input = file.getInputStream()) {
            byte[] header = input.readNBytes(12);
            boolean jpeg = header.length >= 3 && (header[0] & 255) == 0xff && (header[1] & 255) == 0xd8 && (header[2] & 255) == 0xff;
            boolean png = header.length >= 8 && Arrays.equals(Arrays.copyOf(header, 8), new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a});
            boolean webp = header.length >= 12 && new String(header, 0, 4, StandardCharsets.US_ASCII).equals("RIFF") && new String(header, 8, 4, StandardCharsets.US_ASCII).equals("WEBP");
            if (!((jpeg && (extension.equals(".jpg") || extension.equals(".jpeg"))) ||
                    (png && extension.equals(".png")) || (webp && extension.equals(".webp")))) {
                throw new IllegalArgumentException("Image contents do not match the file type");
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read image", e);
        }

        if (imageKitProperties == null || !imageKitProperties.isConfigured() || imageKitClient == null) {
            throw new IllegalStateException("ImageKit is not configured. Set IMAGEKIT_PRIVATE_KEY in .env or environment variables.");
        }

        String safePrefix = (prefix != null && !prefix.isBlank()) ? prefix + "-" : "";
        String storedFilename = safePrefix + UUID.randomUUID() + extension;

        try {
            String contentType = switch (extension) {
                case ".jpg", ".jpeg" -> "image/jpeg";
                case ".png" -> "image/png";
                case ".webp" -> "image/webp";
                default -> throw new IllegalStateException("Unsupported image type");
            };
            return imageKitClient.upload(file.getBytes(), storedFilename, contentType);
        } catch (IOException e) {
            throw new RuntimeException("Failed to read file " + originalFilename, e);
        }
    }
   
    // Only delete managed ImageKit filenames created by this application.
    public void deleteManagedImage(String imagePath) {
        if (imagePath == null || imagePath.isBlank() || imageKitClient == null) return;
        if (!imagePath.startsWith("https://") && !imagePath.startsWith("http://")) return;
        String fileName = extractManagedFileName(imagePath);
        if (fileName != null) {
            imageKitClient.deleteByFileName(fileName);
        }
    }

    private String extractManagedFileName(String url) {
        int queryIdx = url.indexOf('?');
        String clean = queryIdx >= 0 ? url.substring(0, queryIdx) : url;
        int slashIdx = clean.lastIndexOf('/');
        String name = slashIdx >= 0 ? clean.substring(slashIdx + 1) : clean;
        return MANAGED_IMAGE.matcher(name).matches() ? name : null;
    }
}
