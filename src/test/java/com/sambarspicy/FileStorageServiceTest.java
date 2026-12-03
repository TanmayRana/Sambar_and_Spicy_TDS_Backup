package com.sambarspicy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sambarspicy.config.ImageKitProperties;
import com.sambarspicy.service.FileStorageService;
import com.sambarspicy.service.ImageKitClient;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.*;

class FileStorageServiceTest {

    @Test
    void storesImagesOnlyBelowTheLimitAndRequiresImageKitConfig() {
        ImageKitProperties props = new ImageKitProperties();
        props.setPrivateKey("private_test_key");

        String[] uploadedContentType = new String[1];
        ImageKitClient stubClient = new ImageKitClient(props, new ObjectMapper()) {
            @Override
            public String upload(byte[] bytes, String fileName, String contentType) {
                uploadedContentType[0] = contentType;
                return "https://ik.imagekit.io/demo/" + fileName;
            }
        };

        FileStorageService service = new FileStorageService(props, stubClient);
        byte[] data = new byte[99_999];
        byte[] header = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
        System.arraycopy(header, 0, data, 0, header.length);
        String stored = service.storeFile(new MockMultipartFile("file", "image.png", "text/html", data), "dish-1");
        assertEquals("image/png", uploadedContentType[0]);
        assertTrue(stored.startsWith("https://ik.imagekit.io/demo/dish-1-"));

        byte[] tooLarge = new byte[100_000];
        System.arraycopy(header, 0, tooLarge, 0, header.length);
        assertThrows(IllegalArgumentException.class, () -> service.storeFile(
                new MockMultipartFile("file", "image.png", "image/png", tooLarge), "dish-1"));

        ImageKitProperties unconfigured = new ImageKitProperties();
        FileStorageService missingConfigService = new FileStorageService(unconfigured, stubClient);
        assertThrows(IllegalStateException.class, () -> missingConfigService.storeFile(
                new MockMultipartFile("file", "image.png", "image/png", data), "dish-1"));
    }
}
