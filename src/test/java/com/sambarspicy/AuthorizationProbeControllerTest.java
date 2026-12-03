package com.sambarspicy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AuthorizationProbeControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void corsAllowsConfiguredOriginAndRejectsUntrustedVercelOrigin() throws Exception {
        mvc.perform(options("/api/v1/auth/csrf")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
        mvc.perform(options("/api/v1/auth/csrf")
                        .header("Origin", "https://attacker.vercel.app")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Unauthenticated user is denied from protected probe endpoints")
    void unauthenticatedAccessIsDenied() throws Exception {
        mvc.perform(get("/api/admin/probe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/billing/probe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/inventory/probe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/reports/probe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/menu/probe")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    @DisplayName("ADMIN role has full access across all modules including admin and menu mutations")
    void adminHasFullAccess() throws Exception {
        // Admin probe
        mvc.perform(get("/api/admin/probe")).andExpect(status().isOk());

        // Billing probes
        mvc.perform(get("/api/billing/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/billing/probe").with(csrf())).andExpect(status().isOk());

        // Inventory probes
        mvc.perform(get("/api/inventory/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/inventory/probe").with(csrf())).andExpect(status().isOk());

        // Reports probes
        mvc.perform(get("/api/reports/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/reports/probe").with(csrf())).andExpect(status().isOk());

        // Menu probes
        mvc.perform(get("/api/menu/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/menu/probe").with(csrf())).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "cashier", roles = "BILLING")
    @DisplayName("BILLING (Cashier) has access to Billing, Inventory, Reports, and Menu Read, but is FORBIDDEN from Admin and Menu mutations")
    void billingHasAccessToWorkspacesExceptAdminAndMenuMutations() throws Exception {
        // Admin probe: STRICTLY FORBIDDEN
        mvc.perform(get("/api/admin/probe")).andExpect(status().isForbidden());

        // Billing probes: FULL ACCESS
        mvc.perform(get("/api/billing/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/billing/probe").with(csrf())).andExpect(status().isOk());

        // Inventory probes: FULL ACCESS (GET and POST)
        mvc.perform(get("/api/inventory/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/inventory/probe").with(csrf())).andExpect(status().isOk());

        // Reports probes: FULL ACCESS (GET and POST)
        mvc.perform(get("/api/reports/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/reports/probe").with(csrf())).andExpect(status().isOk());

        // Menu probes: READ ONLY (GET is OK, POST is FORBIDDEN)
        mvc.perform(get("/api/menu/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/menu/probe").with(csrf())).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "viewer", roles = "READ_ONLY")
    @DisplayName("READ_ONLY has read-only access to Billing, Inventory, Reports, and Menu, but is FORBIDDEN from Admin and any writes")
    void readOnlyHasReadOnlyAccessToWorkspaces() throws Exception {
        // Admin probe: STRICTLY FORBIDDEN
        mvc.perform(get("/api/admin/probe")).andExpect(status().isForbidden());

        // Billing probes: Read OK, Write FORBIDDEN
        mvc.perform(get("/api/billing/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/billing/probe").with(csrf())).andExpect(status().isForbidden());

        // Inventory probes: Read OK, Write FORBIDDEN
        mvc.perform(get("/api/inventory/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/inventory/probe").with(csrf())).andExpect(status().isForbidden());

        // Reports probes: Read OK, Write FORBIDDEN
        mvc.perform(get("/api/reports/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/reports/probe").with(csrf())).andExpect(status().isForbidden());

        // Menu probes: Read OK, Write FORBIDDEN
        mvc.perform(get("/api/menu/probe")).andExpect(status().isOk());
        mvc.perform(post("/api/menu/probe").with(csrf())).andExpect(status().isForbidden());
    }
}
