package com.sambarspicy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sambarspicy.enums.UserRole;
import com.sambarspicy.model.AuditLog;
import com.sambarspicy.model.Category;
import com.sambarspicy.model.MenuItem;
import com.sambarspicy.model.StoreSetting;
import com.sambarspicy.repository.AuditLogRepository;
import com.sambarspicy.repository.CategoryRepository;
import com.sambarspicy.repository.MenuItemRepository;
import com.sambarspicy.repository.StoreSettingRepository;
import com.sambarspicy.repository.UserRepository;
import com.sambarspicy.security.CustomUserDetails;
import com.sambarspicy.security.JwtTokenProvider;
import com.sambarspicy.service.BillAuditEvent;
import com.sambarspicy.service.BillingAuditListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BillingPerformanceOptimizationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private JwtTokenProvider tokenProvider;
    @Autowired private StoreSettingRepository stores;
    @Autowired private CategoryRepository categories;
    @Autowired private MenuItemRepository menu;
    @Autowired private AuditLogRepository audits;
    @Autowired private PlatformTransactionManager transactionManager;

    @SpyBean private UserRepository userRepository;

    private Long itemId1;
    private Long itemId2;

    @BeforeEach
    void setup() {
        if (stores.findById(1).isEmpty()) {
            stores.saveAndFlush(new StoreSetting("Test store", "Address", "123"));
        }
        Category cat1 = new Category();
        cat1.setName("OptCat1 " + UUID.randomUUID());
        cat1.setIsActive(true);
        cat1 = categories.saveAndFlush(cat1);

        Category cat2 = new Category();
        cat2.setName("OptCat2 " + UUID.randomUUID());
        cat2.setIsActive(true);
        cat2 = categories.saveAndFlush(cat2);

        MenuItem item1 = new MenuItem();
        item1.setCategory(cat1);
        item1.setName("Idli");
        item1.setSellingPrice(new BigDecimal("40.00"));
        item1.setIsAvailable(true);
        itemId1 = menu.saveAndFlush(item1).getId();

        MenuItem item2 = new MenuItem();
        item2.setCategory(cat2);
        item2.setName("Vada");
        item2.setSellingPrice(new BigDecimal("50.00"));
        item2.setIsAvailable(true);
        itemId2 = menu.saveAndFlush(item2).getId();
    }

    @Test
    void jwtAuthenticationUsesTokenClaimsWithoutDatabaseUserLookup() throws Exception {
        CustomUserDetails claimsPrincipal = new CustomUserDetails(1, "admin", "System Admin", UserRole.ADMIN, true);
        String token = tokenProvider.generateAccessToken(claimsPrincipal);

        clearInvocations(userRepository);

        mvc.perform(get("/api/v1/bills/capabilities")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.round_off").value(true));

        verifyNoInteractions(userRepository);
    }

    @Test
    void inactiveJwtClaimIsRejectedWithoutDatabaseLookup() throws Exception {
        CustomUserDetails inactivePrincipal = new CustomUserDetails(2, "cashier", "Cashier", UserRole.BILLING, false);
        String token = tokenProvider.generateAccessToken(inactivePrincipal);

        clearInvocations(userRepository);

        mvc.perform(get("/api/v1/bills/capabilities")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(userRepository);
    }

    @Test
    void multiItemBatchCheckoutPersistsAsyncAuditAfterCommit() throws Exception {
        CustomUserDetails admin = new CustomUserDetails(1, "admin", "System Admin", UserRole.ADMIN, true);
        String token = tokenProvider.generateAccessToken(admin);
        String key = UUID.randomUUID().toString();
        String body = "{\"items\":[" +
                "{\"menu_item_id\":" + itemId1 + ",\"portion\":\"FULL\",\"quantity\":2,\"expected_unit_price\":40.00}," +
                "{\"menu_item_id\":" + itemId2 + ",\"portion\":\"FULL\",\"quantity\":1,\"expected_unit_price\":50.00}" +
                "],\"checkout_key\":\"" + key + "\",\"payment_method\":\"CASH\",\"tendered_amount\":150.00}";

        String response = mvc.perform(post("/api/v1/bills/checkout")
                        .with(csrf())
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.total_amount").value(130.0))
                .andReturn().getResponse().getContentAsString();

        JsonNode json = mapper.readTree(response);
        String billId = String.valueOf(json.get("id").asLong());

        List<AuditLog> found = List.of();
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline) {
            found = audits.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("bill", billId);
            if (!found.isEmpty()) {
                break;
            }
            Thread.sleep(25);
        }
        assertFalse(found.isEmpty(), "Expected async audit log to be persisted after checkout commit");
        assertEquals("CHECKOUT", found.get(0).getAction());
    }

    @Test
    void auditFailureIsLoggedAndDoesNotThrow() {
        AuditLogRepository failingAudits = mock(AuditLogRepository.class);
        doThrow(new RuntimeException("Simulated audit DB failure")).when(failingAudits).save(any(AuditLog.class));

        BillingAuditListener listener = new BillingAuditListener(failingAudits, userRepository, transactionManager);
        assertDoesNotThrow(() -> listener.onBillAudit(new BillAuditEvent(1, "CHECKOUT", "bill", "999")));
    }
}
