package com.sambarspicy.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.sambarspicy.enums.InventoryUnit;
import com.sambarspicy.enums.StockMovementType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class InventoryDtos {
    private InventoryDtos() {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record InventoryItemDto(
            Long id,
            String name,
            String sku,
            InventoryUnit unit,
            BigDecimal currentQty,
            BigDecimal minLimitQty,
            BigDecimal criticalLimitQty,
            BigDecimal avgUnitCost,
            Boolean isActive,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CreateItemRequest(
            @NotBlank @Size(max = 150) String name,
            @Size(max = 60) String sku,
            @NotNull InventoryUnit unit,
            @NotNull @DecimalMin("0.000") BigDecimal currentQty,
            @NotNull @DecimalMin("0.000") BigDecimal minLimitQty,
            @NotNull @DecimalMin("0.000") BigDecimal criticalLimitQty,
            @NotNull @DecimalMin("0.0000") BigDecimal avgUnitCost,
            Boolean isActive
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record UpdateItemRequest(
            @Size(max = 150) String name,
            @Size(max = 60) String sku,
            InventoryUnit unit,
            @DecimalMin("0.000") BigDecimal minLimitQty,
            @DecimalMin("0.000") BigDecimal criticalLimitQty,
            Boolean isActive
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PurchaseLineRequest(
            @NotNull Long inventoryItemId,
            @NotNull @DecimalMin("0.001") BigDecimal quantity,
            @NotNull @DecimalMin("0.0000") BigDecimal unitCost
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CreatePurchaseRequest(
            @NotNull LocalDate businessDate,
            @Size(max = 100) String purchaseReference,
            @Size(max = 150) String supplierName,
            @Size(max = 255) String notes,
            @NotEmpty List<PurchaseLineRequest> lines
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PurchaseLineDto(
            Long id,
            Long purchaseId,
            Long inventoryItemId,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal lineTotal
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record StockPurchaseDto(
            Long id,
            String purchaseReference,
            String supplierName,
            LocalDate businessDate,
            BigDecimal totalAmount,
            String notes,
            Integer createdBy,
            LocalDateTime createdAt,
            List<PurchaseLineDto> lines
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CreateDailyEntryRequest(
            String requestKey,
            @NotNull LocalDate businessDate,
            @NotNull Long inventoryItemId,
            @NotNull @DecimalMin("0.000") BigDecimal usedQty,
            @NotNull @DecimalMin("0.000") BigDecimal wastedQty,
            @Size(max = 255) String notes
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record StockDailyEntryDto(
            Long id,
            String requestKey,
            LocalDate businessDate,
            Long inventoryItemId,
            BigDecimal usedQty,
            BigDecimal wastedQty,
            String notes,
            Integer createdBy,
            LocalDateTime postedAt
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record StockMovementDto(
            Long id,
            Long inventoryItemId,
            LocalDate businessDate,
            StockMovementType movementType,
            BigDecimal quantityDelta,
            BigDecimal costPerUnitSnapshot,
            BigDecimal costAmount,
            BigDecimal balanceAfter,
            Long purchaseLineId,
            Long dailyEntryId,
            String notes,
            Integer recordedBy,
            LocalDateTime recordedAt
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AdjustmentRequest(
            @NotNull LocalDate businessDate,
            @NotNull Long inventoryItemId,
            @NotNull StockMovementType movementType,
            @NotNull @DecimalMin("0.001") BigDecimal quantity,
            @NotBlank @Size(min = 5, max = 255) String notes
    ) {}
}
