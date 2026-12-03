package com.sambarspicy.controller;

import com.sambarspicy.dto.ReportDtos.CreateExpenseRequest;
import com.sambarspicy.dto.ReportDtos.OperatingExpenseDto;
import com.sambarspicy.service.OperatingExpenseService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping({"/api/operating-expenses", "/api/v1/operating-expenses"})
public class OperatingExpenseController {

    private final OperatingExpenseService operatingExpenseService;

    public OperatingExpenseController(OperatingExpenseService operatingExpenseService) {
        this.operatingExpenseService = operatingExpenseService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING', 'READ_ONLY')")
    public List<OperatingExpenseDto> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return operatingExpenseService.getExpenses(from, to);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING')")
    public OperatingExpenseDto create(@Valid @RequestBody CreateExpenseRequest req, Principal principal) {
        return operatingExpenseService.createExpense(req, principal.getName());
    }
}
