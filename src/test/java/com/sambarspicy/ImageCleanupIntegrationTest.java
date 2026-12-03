package com.sambarspicy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sambarspicy.config.ImageKitProperties;
import com.sambarspicy.dto.CategoryRequest;
import com.sambarspicy.dto.MenuItemRequest;
import com.sambarspicy.model.Category;
import com.sambarspicy.model.MenuItem;
import com.sambarspicy.repository.CategoryRepository;
import com.sambarspicy.repository.MenuItemRepository;
import com.sambarspicy.service.CategoryService;
import com.sambarspicy.service.ImageKitClient;
import com.sambarspicy.service.MenuItemService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "imagekit.private-key=private_test_key",
        "imagekit.url-endpoint=https://ik.imagekit.io/test"
})
@ActiveProfiles("test")
class ImageCleanupIntegrationTest {

    @TestConfiguration
    static class InMemoryImageKitConfig {
        static final Set<String> REMOTE_FILES = ConcurrentHashMap.newKeySet();

        @Bean
        @Primary
        ImageKitClient testImageKitClient(ImageKitProperties props, ObjectMapper mapper) {
            return new ImageKitClient(props, mapper) {
                @Override
                public String upload(byte[] bytes, String fileName, String contentType) {
                    REMOTE_FILES.add(fileName);
                    return "https://ik.imagekit.io/test/" + fileName;
                }

                @Override
                public void deleteByFileName(String fileName) {
                    REMOTE_FILES.remove(fileName);
                }
            };
        }
    }

    @Autowired CategoryRepository categories;
    @Autowired MenuItemRepository menuItems;
    @Autowired CategoryService categoryService;
    @Autowired MenuItemService menuItemService;
    @Autowired PlatformTransactionManager transactionManager;

    private MockMultipartFile image() {
        return new MockMultipartFile("file", "photo.png", "image/png",
                new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2});
    }

    private String fileName(String url) {
        return url.substring(url.lastIndexOf('/') + 1);
    }

    @Test
    void categoryAndDishReplacementRemovalAndSharedReferences() {
        Category category = new Category();
        category.setName("Image cleanup category");
        category = categories.saveAndFlush(category);
        Long categoryId = category.getId();
        MenuItem item = menuItems.saveAndFlush(new MenuItem(category, "Image cleanup dish", BigDecimal.TEN));
        Long itemId = item.getId();

        String firstCategory = categoryService.uploadImage(categoryId, image()).getImagePath();
        String secondCategory = categoryService.uploadImage(categoryId, image()).getImagePath();
        awaitCondition(() -> !InMemoryImageKitConfig.REMOTE_FILES.contains(fileName(firstCategory)),
                "replaced category image should be deleted asynchronously");
        assertTrue(InMemoryImageKitConfig.REMOTE_FILES.contains(fileName(secondCategory)));

        String firstDish = menuItemService.uploadImage(itemId, image()).getImagePath();
        String secondDish = menuItemService.uploadImage(itemId, image()).getImagePath();
        awaitCondition(() -> !InMemoryImageKitConfig.REMOTE_FILES.contains(fileName(firstDish)),
                "replaced dish image should be deleted asynchronously");
        assertTrue(InMemoryImageKitConfig.REMOTE_FILES.contains(fileName(secondDish)));

        MenuItemRequest shared = new MenuItemRequest();
        shared.setImagePath(secondCategory);
        menuItemService.updateMenuItem(itemId, shared);
        awaitCondition(() -> !InMemoryImageKitConfig.REMOTE_FILES.contains(fileName(secondDish)),
                "unreferenced dish image should be deleted asynchronously");
        CategoryRequest removeCategory = new CategoryRequest();
        removeCategory.setImagePath(null);
        categoryService.updateCategory(categoryId, removeCategory);
        assertTrue(InMemoryImageKitConfig.REMOTE_FILES.contains(fileName(secondCategory)), "shared images must remain while referenced");
        MenuItemRequest removeDish = new MenuItemRequest();
        removeDish.setImagePath(null);
        menuItemService.updateMenuItem(itemId, removeDish);
        awaitCondition(() -> !InMemoryImageKitConfig.REMOTE_FILES.contains(fileName(secondCategory)),
                "last removal should clean the shared file");
    }

    @Test
    void rollbackPreservesOldFileAndCleansFailedUpload() {
        Category category = new Category();
        category.setName("Image rollback category");
        Long id = categories.saveAndFlush(category).getId();
        String original = categoryService.uploadImage(id, image()).getImagePath();
        int before = InMemoryImageKitConfig.REMOTE_FILES.size();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            categoryService.uploadImage(id, image());
            throw new IllegalStateException("simulate rollback");
        }));
        awaitCondition(() -> InMemoryImageKitConfig.REMOTE_FILES.size() == before,
                "failed upload should be cleaned up asynchronously after rollback");
        assertTrue(InMemoryImageKitConfig.REMOTE_FILES.contains(fileName(original)));
        assertEquals(original, categories.findById(id).orElseThrow().getImagePath());
    }

    private static void awaitCondition(java.util.function.BooleanSupplier condition, String message) {
        long deadlineNanos = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadlineNanos) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(15);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                fail(message);
            }
        }
        assertTrue(condition.getAsBoolean(), message);
    }
}
