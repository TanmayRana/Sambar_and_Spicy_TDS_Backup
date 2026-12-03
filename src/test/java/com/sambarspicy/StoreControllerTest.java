package com.sambarspicy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.sambarspicy.model.StoreSetting;
import com.sambarspicy.model.User;
import com.sambarspicy.repository.AuditLogRepository;
import com.sambarspicy.repository.StoreSettingRepository;
import com.sambarspicy.repository.UserRepository;
import com.sambarspicy.security.CustomUserDetails;
import com.sambarspicy.security.JwtTokenProvider;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StoreControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StoreSettingRepository stores;

    @Autowired private UserRepository users;
    @Autowired private AuditLogRepository audits;
    @Autowired private JwtTokenProvider tokens;

    private String originalStoreName;
    private String originalReceiptFooter;

    @BeforeEach
    void ensureStoreExists() {
        audits.deleteAll();
        StoreSetting store = stores.findById(1).orElseGet(() -> stores.saveAndFlush(new StoreSetting("Test store", "", "")));
        originalStoreName = store.getStoreName();
        originalReceiptFooter = store.getReceiptFooter();
        User admin = users.findById(1).orElseThrow();
        if (!"admin".equals(admin.getUsername()) || !"System Administrator".equals(admin.getFullName())) {
            admin.setUsername("admin");
            admin.setFullName("System Administrator");
            users.saveAndFlush(admin);
        }
    }

    @AfterEach
    void restoreBaselineState() {
        audits.deleteAll();
        StoreSetting store = stores.findById(1).orElse(null);
        if (store != null) {
            store.setStoreName(originalStoreName);
            store.setReceiptFooter(originalReceiptFooter);
            stores.saveAndFlush(store);
        }
        User admin = users.findById(1).orElse(null);
        if (admin != null) {
            admin.setUsername("admin");
            admin.setFullName("System Administrator");
            users.saveAndFlush(admin);
        }
    }

    @Test
    @WithMockUser(username = "cashier", roles = "BILLING")
    void billingCanReadButCannotModifyStore() throws Exception {
        mockMvc.perform(get("/api/v1/store"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency_code").value("INR"));
        mockMvc.perform(patch("/api/v1/admin/store").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"store_name\":\"Changed\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminCanUpdateStoreWithCsrf() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/store").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"store_name\":\"Updated store\",\"receipt_footer\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.store_name").value("Updated store"))
                .andExpect(jsonPath("$.receipt_footer").doesNotExist());
        mockMvc.perform(get("/api/v1/store"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.store_name").value("Updated store"));
        mockMvc.perform(get("/api/v1/admin/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].password_hash").doesNotExist());
        awaitLatestAuditEntityType("store_settings", null);
    }

    @Test
    @WithMockUser(username = "viewer", roles = "READ_ONLY")
    void readOnlyAccountCannotReadAdministrativeUsersOrAudits() throws Exception {
        mockMvc.perform(get("/api/v1/store")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/users")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/audit-logs")).andExpect(status().isForbidden());
    }

    @Test
    void adminCanRenameOwnAccountAndKeepSession() throws Exception {
        String token = tokens.generateAccessToken(new CustomUserDetails(users.findById(1).orElseThrow()));
        mockMvc.perform(patch("/api/v1/admin/users/1").with(csrf())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"Argha\",\"full_name\":\"System Administrator\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("Argha"))
                .andExpect(jsonPath("$.password_hash").doesNotExist());
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("Argha"));
        awaitLatestAuditEntityType("user", token);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void userUpdatesValidateNamesAndProtectAdmin() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/users/1").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"CASHIER\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(patch("/api/v1/admin/users/1").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"is_active\":false}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/v1/admin/users/2").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"full_name\":\"  \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "cashier", roles = "BILLING")
    void billingCannotUpdateUsers() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/users/2").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"full_name\":\"Changed\"}"))
                .andExpect(status().isForbidden());
    }

    private void awaitLatestAuditEntityType(String expectedEntityType, String bearerToken) throws Exception {
        long deadlineNanos = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        AssertionError lastFailure = null;
        while (System.nanoTime() < deadlineNanos) {
            try {
                MockHttpServletRequestBuilder request = get("/api/v1/admin/audit-logs");
                if (bearerToken != null) {
                    request.header("Authorization", "Bearer " + bearerToken);
                }
                mockMvc.perform(request)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$[0].entity_type").value(expectedEntityType));
                return;
            } catch (AssertionError failure) {
                lastFailure = failure;
                Thread.sleep(15);
            }
        }
        if (lastFailure != null) {
            throw lastFailure;
        }
    }
}
