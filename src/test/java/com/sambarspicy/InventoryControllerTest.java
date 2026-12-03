package com.sambarspicy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sambarspicy.dto.InventoryDtos.*;
import com.sambarspicy.enums.InventoryUnit;
import com.sambarspicy.enums.StockMovementType;
import com.sambarspicy.enums.UserRole;
import com.sambarspicy.model.InventoryItem;
import com.sambarspicy.model.User;
import com.sambarspicy.repository.InventoryItemRepository;
import com.sambarspicy.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class InventoryControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private InventoryItemRepository items;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private Long testItemId;

    @BeforeEach
    void setUp() {
        if (users.findByUsername("cashier").isEmpty()) {
            users.saveAndFlush(new User(2, UserRole.BILLING, "cashier", "Counter Cashier", passwordEncoder.encode("Cashier@123")));
        }
        InventoryItem item = new InventoryItem();
        item.setName("Rice " + UUID.randomUUID());
        item.setUnit(InventoryUnit.KG);
        item.setCurrentQty(new BigDecimal("10.000"));
        item.setMinLimitQty(new BigDecimal("5.000"));
        item.setCriticalLimitQty(new BigDecimal("2.000"));
        item.setAvgUnitCost(new BigDecimal("40.0000"));
        item.setIsActive(true);
        testItemId = items.saveAndFlush(item).getId();
    }

    @Test
    @DisplayName("Unauthenticated user is rejected on inventory endpoints")
    void unauthenticatedAccessRejected() throws Exception {
        mvc.perform(get("/api/v1/inventory/items")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/inventory/purchases")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/inventory/daily-entries")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/inventory/movements")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "cashier", roles = "BILLING")
    @DisplayName("Cashier can list inventory items, purchases, daily entries, and movements")
    void cashierCanListInventoryResources() throws Exception {
        mvc.perform(get("/api/v1/inventory/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mvc.perform(get("/api/v1/inventory/purchases"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mvc.perform(get("/api/v1/inventory/daily-entries"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mvc.perform(get("/api/v1/inventory/movements"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    @WithMockUser(username = "cashier", roles = "BILLING")
    @DisplayName("Cashier can create inventory item, purchase, daily entry, and adjustment")
    void cashierCanPerformInventoryMutations() throws Exception {
        // Create Item
        CreateItemRequest createReq = new CreateItemRequest(
                "Dal " + UUID.randomUUID(),
                "DAL-" + UUID.randomUUID().toString().substring(0, 6),
                InventoryUnit.KG,
                new BigDecimal("5.000"),
                new BigDecimal("3.000"),
                new BigDecimal("1.000"),
                new BigDecimal("80.0000"),
                true
        );

        String itemRes = mvc.perform(post("/api/v1/inventory/items")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(createReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.current_qty").value(5.0))
                .andReturn().getResponse().getContentAsString();

        Long newItemId = mapper.readTree(itemRes).get("id").asLong();

        // Update Item
        UpdateItemRequest updateReq = new UpdateItemRequest(
                null,
                null,
                null,
                new BigDecimal("4.000"),
                new BigDecimal("1.500"),
                true
        );
        mvc.perform(patch("/api/v1/inventory/items/" + newItemId)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.min_limit_qty").value(4.0));

        // Create Purchase
        CreatePurchaseRequest purchaseReq = new CreatePurchaseRequest(
                LocalDate.now(),
                "INV-PO-01",
                "Metro Cash & Carry",
                "Fresh Dal stock",
                List.of(new PurchaseLineRequest(newItemId, new BigDecimal("10.000"), new BigDecimal("75.0000")))
        );
        mvc.perform(post("/api/v1/inventory/purchases")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(purchaseReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.total_amount").value(750.0));

        // Create Daily Entry
        CreateDailyEntryRequest dailyReq = new CreateDailyEntryRequest(
                UUID.randomUUID().toString(),
                LocalDate.now(),
                newItemId,
                new BigDecimal("2.000"),
                new BigDecimal("0.500"),
                "Lunch prep"
        );
        mvc.perform(post("/api/v1/inventory/daily-entries")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dailyReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.used_qty").value(2.0))
                .andExpect(jsonPath("$.wasted_qty").value(0.5));

        // Create Adjustment
        AdjustmentRequest adjReq = new AdjustmentRequest(
                LocalDate.now(),
                newItemId,
                StockMovementType.ADJUSTMENT_IN,
                new BigDecimal("1.000"),
                "Found extra pack in storeroom"
        );
        mvc.perform(post("/api/v1/inventory/adjustments")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(adjReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movement_type").value("ADJUSTMENT_IN"));
    }

    @Test
    @WithMockUser(username = "viewer", roles = "READ_ONLY")
    @DisplayName("READ_ONLY user is denied from creating inventory records")
    void readOnlyCannotMutateInventory() throws Exception {
        CreateItemRequest createReq = new CreateItemRequest(
                "Salt " + UUID.randomUUID(),
                null,
                InventoryUnit.KG,
                new BigDecimal("1.000"),
                new BigDecimal("0.500"),
                new BigDecimal("0.100"),
                new BigDecimal("20.0000"),
                true
        );

        mvc.perform(post("/api/v1/inventory/items")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(createReq)))
                .andExpect(status().isForbidden());
    }
}
