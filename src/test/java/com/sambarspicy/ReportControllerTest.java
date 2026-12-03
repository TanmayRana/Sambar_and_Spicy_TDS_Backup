package com.sambarspicy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sambarspicy.dto.ReportDtos.CreateExpenseRequest;
import com.sambarspicy.enums.BillStatus;
import com.sambarspicy.enums.UserRole;
import com.sambarspicy.model.Bill;
import com.sambarspicy.model.User;
import com.sambarspicy.repository.BillRepository;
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

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ReportControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private UserRepository users;

    @Autowired
    private BillRepository bills;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        if (users.findByUsername("cashier").isEmpty()) {
            users.saveAndFlush(new User(2, UserRole.BILLING, "cashier", "Counter Cashier", passwordEncoder.encode("Cashier@123")));
        }
        User cashier = users.findByUsername("cashier").get();
        Bill bill = new Bill(LocalDate.now(), cashier);
        bill.setStatus(BillStatus.PAID);
        bill.setSubtotalAmount(new BigDecimal("120.00"));
        bill.setTotalAmount(new BigDecimal("120.00"));
        bills.saveAndFlush(bill);
    }

    @Test
    @DisplayName("Unauthenticated requests are rejected on reports and operating-expenses")
    void unauthenticatedAccessRejected() throws Exception {
        mvc.perform(get("/api/v1/reports/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/reports/sales")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/reports/items")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/reports/inventory")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/reports/waste")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/operating-expenses")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "cashier", roles = "BILLING")
    @DisplayName("Cashier can fetch all reports endpoints without 404")
    void cashierCanAccessReportsEndpoints() throws Exception {
        mvc.perform(get("/api/v1/reports/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sales_revenue").exists())
                .andExpect(jsonPath("$.trend").isArray());

        mvc.perform(get("/api/v1/reports/sales"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mvc.perform(get("/api/v1/reports/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mvc.perform(get("/api/v1/reports/inventory"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mvc.perform(get("/api/v1/reports/waste"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mvc.perform(get("/api/v1/operating-expenses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mvc.perform(get("/api/v1/reports/export").param("type", "financial-summary"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/reports/export").param("type", "financial-summary").param("format", "pdf"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/reports/export").param("type", "financial-summary").param("format", "xlsx"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "cashier", roles = "BILLING")
    @DisplayName("Cashier can create operating expense")
    void cashierCanCreateOperatingExpense() throws Exception {
        CreateExpenseRequest req = new CreateExpenseRequest(
                LocalDate.now(),
                "Utilities",
                "Electricity Bill",
                new BigDecimal("450.00")
        );

        mvc.perform(post("/api/v1/operating-expenses")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.amount").value(450.0));
    }

    @Test
    @WithMockUser(username = "viewer", roles = "READ_ONLY")
    @DisplayName("READ_ONLY user cannot create operating expense")
    void readOnlyCannotCreateOperatingExpense() throws Exception {
        CreateExpenseRequest req = new CreateExpenseRequest(
                LocalDate.now(),
                "Rent",
                "Store Rent",
                new BigDecimal("10000.00")
        );

        mvc.perform(post("/api/v1/operating-expenses")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());
    }
}
