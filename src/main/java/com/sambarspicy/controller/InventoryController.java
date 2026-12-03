package com.sambarspicy.controller;

import com.sambarspicy.dto.InventoryDtos.*;
import com.sambarspicy.service.InventoryService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping({"/api/inventory", "/api/v1/inventory"})
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping("/items")
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING', 'READ_ONLY')")
    public List<InventoryItemDto> getItems() {
        return inventoryService.getItems();
    }

    @PostMapping("/items")
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING')")
    public InventoryItemDto createItem(@Valid @RequestBody CreateItemRequest req, Principal principal) {
        return inventoryService.createItem(req, principal.getName());
    }

    @PatchMapping("/items/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING')")
    public InventoryItemDto updateItem(@PathVariable Long id,
                                       @Valid @RequestBody UpdateItemRequest req,
                                       Principal principal) {
        return inventoryService.updateItem(id, req, principal.getName());
    }

    @GetMapping("/purchases")
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING', 'READ_ONLY')")
    public List<StockPurchaseDto> getPurchases() {
        return inventoryService.getPurchases();
    }

    @PostMapping("/purchases")
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING')")
    public StockPurchaseDto createPurchase(@Valid @RequestBody CreatePurchaseRequest req, Principal principal) {
        return inventoryService.createPurchase(req, principal.getName());
    }

    @GetMapping("/daily-entries")
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING', 'READ_ONLY')")
    public List<StockDailyEntryDto> getDailyEntries() {
        return inventoryService.getDailyEntries();
    }

    @PostMapping("/daily-entries")
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING')")
    public StockDailyEntryDto createDailyEntry(@Valid @RequestBody CreateDailyEntryRequest req, Principal principal) {
        return inventoryService.createDailyEntry(req, principal.getName());
    }

    @GetMapping("/movements")
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING', 'READ_ONLY')")
    public List<StockMovementDto> getMovements() {
        return inventoryService.getMovements();
    }

    @PostMapping("/adjustments")
    @PreAuthorize("hasAnyRole('ADMIN', 'BILLING')")
    public StockMovementDto createAdjustment(@Valid @RequestBody AdjustmentRequest req, Principal principal) {
        return inventoryService.createAdjustment(req, principal.getName());
    }
}
