package com.sambarspicy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sambarspicy.controller.AdminReadController.ResetPasswordRequest;
import com.sambarspicy.enums.UserRole;
import com.sambarspicy.model.User;
import com.sambarspicy.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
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

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminUserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        if (users.findById(1).isEmpty()) {
            users.saveAndFlush(new User(1, UserRole.ADMIN, "admin", "Admin", passwordEncoder.encode("Admin@123")));
        }
        if (users.findById(2).isEmpty()) {
            users.saveAndFlush(new User(2, UserRole.BILLING, "cashier", "Cashier", passwordEncoder.encode("Cashier@123")));
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN"})
    void adminCanResetUserPasswordSuccessfully() throws Exception {
        String newPassword = "NewSecretPassword@123";
        ResetPasswordRequest request = new ResetPasswordRequest(newPassword);

        mockMvc.perform(post("/api/v1/admin/users/2/reset-password")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password reset successfully"));

        User updatedUser = users.findById(2).orElseThrow();
        assertTrue(passwordEncoder.matches(newPassword, updatedUser.getPasswordHash()));
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN"})
    void passwordTooShortReturnsBadRequest() throws Exception {
        ResetPasswordRequest request = new ResetPasswordRequest("short");

        mockMvc.perform(post("/api/v1/admin/users/2/reset-password")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "cashier", roles = {"BILLING"})
    void nonAdminCannotResetPassword() throws Exception {
        ResetPasswordRequest request = new ResetPasswordRequest("NewSecretPassword@123");

        mockMvc.perform(post("/api/v1/admin/users/2/reset-password")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }
}
