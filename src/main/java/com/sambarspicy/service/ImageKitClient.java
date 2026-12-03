package com.sambarspicy.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sambarspicy.config.ImageKitProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

/**
 * Lightweight ImageKit REST API client for uploading and deleting menu/category images.
 */
@Component
public class ImageKitClient {

    private static final Logger log = LoggerFactory.getLogger(ImageKitClient.class);

    private final ImageKitProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public ImageKitClient(ImageKitProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public String upload(byte[] bytes, String fileName, String contentType) {
        if (!properties.isConfigured()) {
            throw new IllegalStateException("ImageKit is not configured. Set IMAGEKIT_PRIVATE_KEY in .env or environment variables.");
        }

        String boundary = "----ImageKitBoundary" + UUID.randomUUID();
        byte[] body = buildMultipartBody(boundary, bytes, fileName, contentType);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(properties.getUploadUrl()))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", basicAuthHeader())
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("ImageKit upload failed for {} (HTTP {}): {}", fileName, response.statusCode(), response.body());
                throw new IllegalStateException("ImageKit upload failed with HTTP " + response.statusCode());
            }
            JsonNode json = objectMapper.readTree(response.body());
            String url = json.path("url").asText("");
            if (url.isBlank()) {
                throw new IllegalStateException("ImageKit upload response did not contain a file URL");
            }
            return url;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("ImageKit upload was interrupted", e);
        } catch (IOException e) {
            throw new IllegalStateException("Could not upload image to ImageKit", e);
        }
    }

    public void deleteByFileName(String fileName) {
        if (!properties.isConfigured() || fileName == null || fileName.isBlank()) {
            return;
        }
        try {
            String query = URLEncoder.encode("name=\"" + fileName + "\"", StandardCharsets.UTF_8);
            String searchUrl = properties.getApiBaseUrl().replaceAll("/+$", "") + "/files?searchQuery=" + query;
            HttpRequest searchReq = HttpRequest.newBuilder()
                    .uri(URI.create(searchUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", basicAuthHeader())
                    .GET()
                    .build();

            HttpResponse<String> searchRes = httpClient.send(searchReq, HttpResponse.BodyHandlers.ofString());
            if (searchRes.statusCode() < 200 || searchRes.statusCode() >= 300) {
                log.warn("ImageKit file lookup failed for {} (HTTP {})", fileName, searchRes.statusCode());
                return;
            }
            JsonNode files = objectMapper.readTree(searchRes.body());
            if (!files.isArray()) return;
            for (JsonNode file : files) {
                String fileId = file.path("fileId").asText("");
                if (!fileId.isBlank()) {
                    deleteByFileId(fileId);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted while deleting ImageKit file {}", fileName, e);
        } catch (Exception e) {
            log.warn("Could not remove obsolete ImageKit image {}", fileName, e);
        }
    }

    private void deleteByFileId(String fileId) throws IOException, InterruptedException {
        String deleteUrl = properties.getApiBaseUrl().replaceAll("/+$", "") + "/files/" + fileId;
        HttpRequest deleteReq = HttpRequest.newBuilder()
                .uri(URI.create(deleteUrl))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", basicAuthHeader())
                .DELETE()
                .build();
        HttpResponse<String> res = httpClient.send(deleteReq, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            log.warn("ImageKit delete failed for fileId {} (HTTP {})", fileId, res.statusCode());
        }
    }

    private String basicAuthHeader() {
        String credentials = properties.getPrivateKey().trim() + ":";
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }

    private byte[] buildMultipartBody(String boundary, byte[] fileBytes, String fileName, String contentType) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writeField(out, boundary, "fileName", fileName);
            writeField(out, boundary, "useUniqueFileName", "false");
            if (properties.getFolder() != null && !properties.getFolder().isBlank()) {
                writeField(out, boundary, "folder", properties.getFolder().trim());
            }
            out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Type: " + (contentType != null ? contentType : "application/octet-stream") + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(fileBytes);
            out.write("\r\n".getBytes(StandardCharsets.UTF_8));
            out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to build ImageKit upload payload", e);
        }
    }

    private void writeField(ByteArrayOutputStream out, String boundary, String name, String value) throws IOException {
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(value.getBytes(StandardCharsets.UTF_8));
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }
}