package com.sambarspicy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.sambarspicy.enums.InventoryUnit;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class ReportDtos {
    private ReportDtos() {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record OperatingExpenseDto(
            Long id,
            LocalDate businessDate,
            String expenseCategory,
            String description,
            BigDecimal amount,
            Integer createdBy,
            LocalDateTime createdAt
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CreateExpenseRequest(
            @NotNull LocalDate businessDate,
            @NotBlank @Size(max = 60) String expenseCategory,
            @NotBlank @Size(max = 255) String description,
            @NotNull @DecimalMin("0.01") BigDecimal amount
    ) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SalesTrendPoint(
            String businessDate,
            BigDecimal salesRevenue,
            BigDecimal stockUsedCost,
            BigDecimal wasteCost,
            BigDecimal stockAdjustmentLoss,
            BigDecimal operatingExpense,
            BigDecimal contributionAfterStockCost,
            BigDecimal estimatedOperatingProfit,
            BigDecimal wasteRatioPercent,
            BigDecimal estimatedOperatingMarginPercent,
            BigDecimal purchaseCashOutflow
    ) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record FinancialSummaryResponse(
            BigDecimal salesRevenue,
            BigDecimal stockUsedCost,
            BigDecimal wasteCost,
            BigDecimal stockAdjustmentLoss,
            BigDecimal operatingExpense,
            BigDecimal contributionAfterStockCost,
            BigDecimal estimatedOperatingProfit,
            BigDecimal wasteRatioPercent,
            BigDecimal estimatedOperatingMarginPercent,
            BigDecimal purchaseCashOutflow,
            List<SalesTrendPoint> trend
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SimpleBillDto(
            Long id,
            String billNumber,
            String checkoutKey,
            String clientBillId,
            LocalDate businessDate,
            String status,
            String holdLabel,
            Integer itemCount,
            BigDecimal subtotalAmount,
            BigDecimal discountAmount,
            BigDecimal roundOffAmount,
            BigDecimal totalAmount,
            String note,
            String storeNameSnapshot,
            String storeAddressSnapshot,
            String storePhoneSnapshot,
            Integer createdBy,
            Integer paidBy,
            Integer cancelledBy,
            String cancelReason,
            LocalDateTime createdAt,
            LocalDateTime heldAt,
            LocalDateTime paidAt,
            LocalDateTime cancelledAt,
            LocalDateTime updatedAt
    ) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SalesLedgerRow(
            SimpleBillDto bill,
            List<BillingDtos.Line> items,
            BillingDtos.Payment payment,
            String cashier
    ) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record MenuItemSalesRow(
            LocalDate businessDate,
            Long menuItemId,
            String itemName,
            BigDecimal quantitySold,
            BigDecimal salesRevenue,
            BigDecimal quantityMissingCost,
            BigDecimal estimatedItemCost,
            BigDecimal estimatedItemProfit
    ) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record InventorySummaryRow(
            Long inventoryItemId,
            String name,
            InventoryUnit unit,
            BigDecimal openingQty,
            BigDecimal openingValue,
            BigDecimal purchaseQty,
            BigDecimal purchaseValue,
            BigDecimal usedQty,
            BigDecimal wasteQty,
            BigDecimal adjustmentQty,
            BigDecimal closingQty,
            BigDecimal closingValue
    ) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record WasteAnalysisRow(
            Long inventoryItemId,
            String name,
            InventoryUnit unit,
            BigDecimal usedQty,
            BigDecimal usedCost,
            BigDecimal wasteQty,
            BigDecimal wasteCost,
            BigDecimal wasteRatioPercent
    ) {}
}
