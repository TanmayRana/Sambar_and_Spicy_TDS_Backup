package com.sambarspicy.service;

import com.sambarspicy.dto.BillingDtos;
import com.sambarspicy.dto.ReportDtos.*;
import com.sambarspicy.enums.BillStatus;
import com.sambarspicy.enums.StockMovementType;
import com.sambarspicy.model.*;
import com.sambarspicy.model.view.VwDailyFinancialSummary;
import com.sambarspicy.model.view.VwDailyMenuItemSales;
import com.sambarspicy.repository.*;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ReportService {

    private final VwDailyFinancialSummaryRepository financialSummaryRepo;
    private final VwDailyMenuItemSalesRepository menuItemSalesRepo;
    private final BillRepository billRepo;
    private final StockPurchaseRepository stockPurchaseRepo;
    private final StockMovementRepository stockMovementRepo;
    private final InventoryItemRepository inventoryItemRepo;

    public ReportService(VwDailyFinancialSummaryRepository financialSummaryRepo,
                         VwDailyMenuItemSalesRepository menuItemSalesRepo,
                         BillRepository billRepo,
                         StockPurchaseRepository stockPurchaseRepo,
                         StockMovementRepository stockMovementRepo,
                         InventoryItemRepository inventoryItemRepo) {
        this.financialSummaryRepo = financialSummaryRepo;
        this.menuItemSalesRepo = menuItemSalesRepo;
        this.billRepo = billRepo;
        this.stockPurchaseRepo = stockPurchaseRepo;
        this.stockMovementRepo = stockMovementRepo;
        this.inventoryItemRepo = inventoryItemRepo;
    }

    private static LocalDate defaultStart(LocalDate d) {
        return d != null ? d : LocalDate.of(2000, 1, 1);
    }

    private static LocalDate defaultEnd(LocalDate d) {
        return d != null ? d : LocalDate.of(2099, 12, 31);
    }

    private static BigDecimal zeroIfNull(BigDecimal val) {
        return val != null ? val : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    @Transactional(readOnly = true)
    public FinancialSummaryResponse getFinancialSummary(LocalDate from, LocalDate to) {
        LocalDate start = defaultStart(from);
        LocalDate end = defaultEnd(to);

        List<VwDailyFinancialSummary> dailyRows = financialSummaryRepo.findByBusinessDateBetweenOrderByBusinessDateDesc(start, end);
        List<StockPurchase> purchases = stockPurchaseRepo.findByBusinessDateBetweenOrderByBusinessDateDesc(start, end);

        Map<LocalDate, BigDecimal> purchasesByDate = new HashMap<>();
        BigDecimal totalPurchases = BigDecimal.ZERO;
        for (StockPurchase p : purchases) {
            BigDecimal amt = zeroIfNull(p.getTotalAmount());
            totalPurchases = totalPurchases.add(amt);
            purchasesByDate.merge(p.getBusinessDate(), amt, BigDecimal::add);
        }

        BigDecimal salesRevenue = BigDecimal.ZERO;
        BigDecimal stockUsedCost = BigDecimal.ZERO;
        BigDecimal wasteCost = BigDecimal.ZERO;
        BigDecimal stockAdjustmentLoss = BigDecimal.ZERO;
        BigDecimal operatingExpense = BigDecimal.ZERO;

        for (VwDailyFinancialSummary r : dailyRows) {
            salesRevenue = salesRevenue.add(zeroIfNull(r.getSalesRevenue()));
            stockUsedCost = stockUsedCost.add(zeroIfNull(r.getStockUsedCost()));
            wasteCost = wasteCost.add(zeroIfNull(r.getWasteCost()));
            stockAdjustmentLoss = stockAdjustmentLoss.add(zeroIfNull(r.getStockAdjustmentLoss()));
            operatingExpense = operatingExpense.add(zeroIfNull(r.getOperatingExpense()));
        }

        BigDecimal contributionAfterStockCost = salesRevenue.subtract(stockUsedCost)
                .subtract(wasteCost)
                .subtract(stockAdjustmentLoss)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal estimatedOperatingProfit = contributionAfterStockCost.subtract(operatingExpense)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal wasteRatioPercent = null;
        BigDecimal stockAndWaste = stockUsedCost.add(wasteCost);
        if (stockAndWaste.compareTo(BigDecimal.ZERO) > 0) {
            wasteRatioPercent = wasteCost.multiply(new BigDecimal("100")).divide(stockAndWaste, 2, RoundingMode.HALF_UP);
        }

        BigDecimal estimatedOperatingMarginPercent = null;
        if (salesRevenue.compareTo(BigDecimal.ZERO) > 0) {
            estimatedOperatingMarginPercent = estimatedOperatingProfit.multiply(new BigDecimal("100")).divide(salesRevenue, 2, RoundingMode.HALF_UP);
        }

        List<SalesTrendPoint> trend = dailyRows.stream()
                .sorted(Comparator.comparing(VwDailyFinancialSummary::getBusinessDate))
                .map(r -> {
                    BigDecimal dailyPurchases = purchasesByDate.getOrDefault(r.getBusinessDate(), BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                    return new SalesTrendPoint(
                            r.getBusinessDate().toString(),
                            zeroIfNull(r.getSalesRevenue()),
                            zeroIfNull(r.getStockUsedCost()),
                            zeroIfNull(r.getWasteCost()),
                            zeroIfNull(r.getStockAdjustmentLoss()),
                            zeroIfNull(r.getOperatingExpense()),
                            zeroIfNull(r.getContributionAfterStockCost()),
                            zeroIfNull(r.getEstimatedOperatingProfit()),
                            r.getWasteRatioPercent(),
                            r.getEstimatedOperatingMarginPercent(),
                            dailyPurchases
                    );
                })
                .toList();

        return new FinancialSummaryResponse(
                salesRevenue.setScale(2, RoundingMode.HALF_UP),
                stockUsedCost.setScale(2, RoundingMode.HALF_UP),
                wasteCost.setScale(2, RoundingMode.HALF_UP),
                stockAdjustmentLoss.setScale(2, RoundingMode.HALF_UP),
                operatingExpense.setScale(2, RoundingMode.HALF_UP),
                contributionAfterStockCost,
                estimatedOperatingProfit,
                wasteRatioPercent,
                estimatedOperatingMarginPercent,
                totalPurchases.setScale(2, RoundingMode.HALF_UP),
                trend
        );
    }

    @Transactional(readOnly = true)
    public List<SalesLedgerRow> getSalesLedger(LocalDate from, LocalDate to) {
        LocalDate start = defaultStart(from);
        LocalDate end = defaultEnd(to);

        List<Bill> bills = billRepo.findByBusinessDateBetweenOrderByCreatedAtDesc(start, end);

        return bills.stream()
                .filter(b -> b.getStatus() == BillStatus.PAID)
                .map(this::toSalesLedgerRow)
                .toList();
    }

    private SalesLedgerRow toSalesLedgerRow(Bill bill) {
        SimpleBillDto billDto = new SimpleBillDto(
                bill.getId(),
                bill.getBillNumber(),
                bill.getCheckoutKey(),
                bill.getClientBillId(),
                bill.getBusinessDate(),
                bill.getStatus().name(),
                bill.getHoldLabel(),
                bill.getItemCount(),
                bill.getSubtotalAmount(),
                bill.getDiscountAmount(),
                bill.getRoundOffAmount(),
                bill.getTotalAmount(),
                bill.getNote(),
                bill.getStoreNameSnapshot(),
                bill.getStoreAddressSnapshot(),
                bill.getStorePhoneSnapshot(),
                bill.getCreatedBy() != null ? bill.getCreatedBy().getId() : null,
                bill.getPaidBy() != null ? bill.getPaidBy().getId() : null,
                bill.getCancelledBy() != null ? bill.getCancelledBy().getId() : null,
                bill.getCancelReason(),
                bill.getCreatedAt(),
                bill.getHeldAt(),
                bill.getPaidAt(),
                bill.getCancelledAt(),
                bill.getUpdatedAt()
        );

        List<BillingDtos.Line> items = bill.getBillItems().stream().map(x -> new BillingDtos.Line(
                x.getId(),
                bill.getId(),
                x.getMenuItem().getId(),
                x.getPortion(),
                x.getItemNameSnapshot(),
                x.getQuantity(),
                x.getUnitPrice(),
                x.getEstimatedUnitCostSnapshot(),
                x.getLineDiscountAmount(),
                x.getLineTotal(),
                x.getLineNetTotal(),
                x.getCreatedAt()
        )).toList();

        BillPayment p = bill.getPayment();
        BillingDtos.Payment payment = p == null ? null : new BillingDtos.Payment(
                p.getId(),
                bill.getId(),
                p.getPaymentMethod(),
                p.getAmount(),
                p.getTenderedAmount(),
                p.getChangeAmount(),
                p.getReferenceNumber(),
                p.getRecordedBy() != null ? p.getRecordedBy().getId() : null,
                p.getRecordedAt()
        );

        String cashier = bill.getPaidBy() != null ? bill.getPaidBy().getFullName() : "Unknown";
        return new SalesLedgerRow(billDto, items, payment, cashier);
    }

    @Transactional(readOnly = true)
    public List<MenuItemSalesRow> getMenuItemSales(LocalDate from, LocalDate to) {
        LocalDate start = defaultStart(from);
        LocalDate end = defaultEnd(to);

        List<VwDailyMenuItemSales> rows = menuItemSalesRepo.findByBusinessDateBetweenOrderByBusinessDateDesc(start, end);
        return rows.stream().map(r -> new MenuItemSalesRow(
                r.getBusinessDate(),
                r.getMenuItemId(),
                r.getItemName(),
                r.getQuantitySold(),
                r.getSalesRevenue(),
                r.getQuantityMissingCost(),
                r.getEstimatedItemCost(),
                r.getEstimatedItemProfit()
        )).toList();
    }

    @Transactional(readOnly = true)
    public List<InventorySummaryRow> getInventorySummary(LocalDate from, LocalDate to) {
        List<InventoryItem> items = inventoryItemRepo.findAll(Sort.by("name"));
        List<StockMovement> allMovements = stockMovementRepo.findAll();

        return items.stream().map(item -> {
            List<StockMovement> itemMovements = allMovements.stream()
                    .filter(m -> m.getInventoryItem().getId().equals(item.getId()))
                    .toList();

            List<StockMovement> before = itemMovements.stream()
                    .filter(m -> from != null && m.getBusinessDate().compareTo(from) < 0)
                    .toList();

            List<StockMovement> range = itemMovements.stream()
                    .filter(m -> (from == null || m.getBusinessDate().compareTo(from) >= 0) &&
                                 (to == null || m.getBusinessDate().compareTo(to) <= 0))
                    .toList();

            BigDecimal openingQty = before.stream()
                    .map(StockMovement::getQuantityDelta)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);

            BigDecimal openingValue = before.stream()
                    .map(m -> m.getQuantityDelta().compareTo(BigDecimal.ZERO) < 0
                            ? m.getCostAmount().negate()
                            : m.getCostAmount())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);

            BigDecimal purchaseQty = range.stream()
                    .filter(m -> m.getMovementType() == StockMovementType.PURCHASE)
                    .map(StockMovement::getQuantityDelta)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);

            BigDecimal purchaseValue = range.stream()
                    .filter(m -> m.getMovementType() == StockMovementType.PURCHASE)
                    .map(StockMovement::getCostAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);

            BigDecimal usedQty = range.stream()
                    .filter(m -> m.getMovementType() == StockMovementType.DAILY_USE)
                    .map(m -> m.getQuantityDelta().negate())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);

            BigDecimal wasteQty = range.stream()
                    .filter(m -> m.getMovementType() == StockMovementType.WASTE)
                    .map(m -> m.getQuantityDelta().negate())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);

            BigDecimal adjustmentQty = range.stream()
                    .filter(m -> m.getMovementType() == StockMovementType.ADJUSTMENT_IN ||
                                 m.getMovementType() == StockMovementType.ADJUSTMENT_OUT)
                    .map(StockMovement::getQuantityDelta)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);

            BigDecimal rangeDelta = range.stream()
                    .map(StockMovement::getQuantityDelta)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal closingQty = openingQty.add(rangeDelta).setScale(3, RoundingMode.HALF_UP);

            BigDecimal rangeValueDelta = range.stream()
                    .map(m -> m.getQuantityDelta().compareTo(BigDecimal.ZERO) < 0
                            ? m.getCostAmount().negate()
                            : m.getCostAmount())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal closingValue = openingValue.add(rangeValueDelta).setScale(2, RoundingMode.HALF_UP);

            return new InventorySummaryRow(
                    item.getId(),
                    item.getName(),
                    item.getUnit(),
                    openingQty,
                    openingValue,
                    purchaseQty,
                    purchaseValue,
                    usedQty,
                    wasteQty,
                    adjustmentQty,
                    closingQty,
                    closingValue
            );
        }).toList();
    }

    @Transactional(readOnly = true)
    public List<WasteAnalysisRow> getWasteAnalysis(LocalDate from, LocalDate to) {
        List<InventoryItem> items = inventoryItemRepo.findAll(Sort.by("name"));
        List<StockMovement> allMovements = stockMovementRepo.findAll();

        return items.stream().map(item -> {
            List<StockMovement> range = allMovements.stream()
                    .filter(m -> m.getInventoryItem().getId().equals(item.getId()))
                    .filter(m -> (from == null || m.getBusinessDate().compareTo(from) >= 0) &&
                                 (to == null || m.getBusinessDate().compareTo(to) <= 0))
                    .toList();

            BigDecimal usedQty = range.stream()
                    .filter(m -> m.getMovementType() == StockMovementType.DAILY_USE)
                    .map(m -> m.getQuantityDelta().negate())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);

            BigDecimal usedCost = range.stream()
                    .filter(m -> m.getMovementType() == StockMovementType.DAILY_USE)
                    .map(StockMovement::getCostAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);

            BigDecimal wasteQty = range.stream()
                    .filter(m -> m.getMovementType() == StockMovementType.WASTE)
                    .map(m -> m.getQuantityDelta().negate())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(3, RoundingMode.HALF_UP);

            BigDecimal wasteCost = range.stream()
                    .filter(m -> m.getMovementType() == StockMovementType.WASTE)
                    .map(StockMovement::getCostAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);

            BigDecimal totalCost = usedCost.add(wasteCost);
            BigDecimal wasteRatioPercent = null;
            if (totalCost.compareTo(BigDecimal.ZERO) > 0) {
                wasteRatioPercent = wasteCost.multiply(new BigDecimal("100")).divide(totalCost, 2, RoundingMode.HALF_UP);
            }

            return new WasteAnalysisRow(
                    item.getId(),
                    item.getName(),
                    item.getUnit(),
                    usedQty,
                    usedCost,
                    wasteQty,
                    wasteCost,
                    wasteRatioPercent
            );
        }).toList();
    }

    @Transactional(readOnly = true)
    public byte[] exportReport(String type, String format, LocalDate from, LocalDate to) {
        StringBuilder sb = new StringBuilder();
        if ("financial-summary".equalsIgnoreCase(type)) {
            FinancialSummaryResponse summary = getFinancialSummary(from, to);
            sb.append("Sales Revenue,Stock Used Cost,Waste Cost,Adjustment Loss,Operating Expense,Operating Profit,Purchase Outflow\n");
            sb.append(String.format("%s,%s,%s,%s,%s,%s,%s\n",
                    summary.salesRevenue(), summary.stockUsedCost(), summary.wasteCost(),
                    summary.stockAdjustmentLoss(), summary.operatingExpense(), summary.estimatedOperatingProfit(),
                    summary.purchaseCashOutflow()));
        } else if ("menu-item-sales".equalsIgnoreCase(type)) {
            List<MenuItemSalesRow> rows = getMenuItemSales(from, to);
            sb.append("Business Date,Item Name,Quantity Sold,Sales Revenue,Estimated Profit\n");
            for (MenuItemSalesRow r : rows) {
                sb.append(String.format("%s,%s,%s,%s,%s\n",
                        r.businessDate(), csvCell(r.itemName()), r.quantitySold(), r.salesRevenue(), r.estimatedItemProfit()));
            }
        } else if ("inventory-summary".equalsIgnoreCase(type)) {
            List<InventorySummaryRow> rows = getInventorySummary(from, to);
            sb.append("Item Name,Unit,Opening Qty,Opening Value,Purchase Qty,Used Qty,Waste Qty,Closing Qty,Closing Value\n");
            for (InventorySummaryRow r : rows) {
                sb.append(String.format("%s,%s,%s,%s,%s,%s,%s,%s,%s\n",
                        csvCell(r.name()), r.unit(), r.openingQty(), r.openingValue(), r.purchaseQty(),
                        r.usedQty(), r.wasteQty(), r.closingQty(), r.closingValue()));
            }
        } else {
            throw new IllegalArgumentException("Unsupported report type");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String csvCell(String value) {
        String text = value == null ? "" : value;
        String trimmed = text.stripLeading();
        if ((!text.isEmpty() && "\t\r\n".indexOf(text.charAt(0)) >= 0)
                || (!trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0)) >= 0)) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
