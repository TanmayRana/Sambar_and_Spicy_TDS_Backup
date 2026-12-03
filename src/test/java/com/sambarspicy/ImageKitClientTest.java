package com.sambarspicy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sambarspicy.config.ImageKitProperties;
import com.sambarspicy.service.FileStorageService;
import com.sambarspicy.service.ImageKitClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ImageKitClientTest {

    @Test
    void uploadsAndDeletesManagedImageViaImageKitApi() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> deletedId = new AtomicReference<>();

        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/upload", exchange -> {
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] response = "{\"fileId\":\"ik-file-123\",\"url\":\"https://ik.imagekit.io/demo/dish-1-00000000-0000-0000-0000-000000000000.png\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.createContext("/v1/files", exchange -> {
            if ("GET".equals(exchange.getRequestMethod())) {
                byte[] response = "[{\"fileId\":\"ik-file-123\"}]".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } else if ("DELETE".equals(exchange.getRequestMethod())) {
                deletedId.set(exchange.getRequestURI().getPath());
                exchange.sendResponseHeaders(204, -1);
            }
            exchange.close();
        });
        server.start();

        try {
            int port = server.getAddress().getPort();
            ImageKitProperties props = new ImageKitProperties();
            props.setPrivateKey("private_test_key");
            props.setUrlEndpoint("https://ik.imagekit.io/demo");
            props.setUploadUrl("http://127.0.0.1:" + port + "/upload");
            props.setApiBaseUrl("http://127.0.0.1:" + port + "/v1");

            ImageKitClient client = new ImageKitClient(props, new ObjectMapper());
            FileStorageService storage = new FileStorageService(props, client);

            byte[] png = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3};
            String url = storage.storeFile(new MockMultipartFile("file", "dish.png", "image/png", png), "dish-1");

            assertTrue(url.startsWith("https://ik.imagekit.io/demo/"));
            assertTrue(authHeader.get().startsWith("Basic "));

            storage.deleteManagedImage(url);
            assertEquals("/v1/files/ik-file-123", deletedId.get());
        } finally {
            server.stop(0);
        }
    }
}
