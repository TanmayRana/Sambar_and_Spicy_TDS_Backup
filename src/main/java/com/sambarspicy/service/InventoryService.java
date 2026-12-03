package com.sambarspicy.service;

import com.sambarspicy.dto.InventoryDtos.*;
import com.sambarspicy.enums.NotificationSeverity;
import com.sambarspicy.enums.NotificationStatus;
import com.sambarspicy.enums.StockMovementType;
import com.sambarspicy.exception.ConflictException;
import com.sambarspicy.exception.DuplicateResourceException;
import com.sambarspicy.exception.ResourceNotFoundException;
import com.sambarspicy.model.*;
import com.sambarspicy.repository.*;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

@Service
public class InventoryService {

    private static final ZoneId INDIA_ZONE = ZoneId.of("Asia/Kolkata");

    private final InventoryItemRepository inventoryItems;
    private final StockPurchaseRepository stockPurchases;
    private final StockPurchaseLineRepository stockPurchaseLines;
    private final StockDailyEntryRepository stockDailyEntries;
    private final StockMovementRepository stockMovements;
    private final NotificationRepository notifications;
    private final UserRepository users;
    private final SequenceSyncService sequenceSyncService;

    public InventoryService(InventoryItemRepository inventoryItems,
                            StockPurchaseRepository stockPurchases,
                            StockPurchaseLineRepository stockPurchaseLines,
                            StockDailyEntryRepository stockDailyEntries,
                            StockMovementRepository stockMovements,
                            NotificationRepository notifications,
                            UserRepository users,
                            SequenceSyncService sequenceSyncService) {
        this.inventoryItems = inventoryItems;
        this.stockPurchases = stockPurchases;
        this.stockPurchaseLines = stockPurchaseLines;
        this.stockDailyEntries = stockDailyEntries;
        this.stockMovements = stockMovements;
        this.notifications = notifications;
        this.users = users;
        this.sequenceSyncService = sequenceSyncService;
    }

    private User getActor(String username) {
        return users.findByUsername(username)
                .filter(User::getIsActive)
                .orElseThrow(() -> new ResourceNotFoundException("Active user not found"));
    }

    @Transactional(readOnly = true)
    public List<InventoryItemDto> getItems() {
        return inventoryItems.findAll(Sort.by("id")).stream()
                .map(this::toItemDto)
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public InventoryItemDto createItem(CreateItemRequest req, String username) {
        return sequenceSyncService.executeWithSequenceRecovery(
                List.of("inventory_items", "stock_movements", "notifications"),
                () -> {
                    String name = req.name().trim();
                    if (inventoryItems.findByName(name).isPresent()) {
                        throw new DuplicateResourceException("Inventory item with name '" + name + "' already exists");
                    }
                    String sku = req.sku() != null && !req.sku().trim().isEmpty() ? req.sku().trim() : null;
                    if (sku != null && inventoryItems.findBySku(sku).isPresent()) {
                        throw new DuplicateResourceException("Inventory item with SKU '" + sku + "' already exists");
                    }
                    if (req.criticalLimitQty().compareTo(req.minLimitQty()) > 0) {
                        throw new IllegalArgumentException("Critical limit cannot exceed minimum limit");
                    }

                    User actor = getActor(username);
                    InventoryItem item = new InventoryItem();
                    item.setName(name);
                    item.setSku(sku);
                    item.setUnit(req.unit());
                    item.setCurrentQty(BigDecimal.ZERO);
                    item.setMinLimitQty(req.minLimitQty());
                    item.setCriticalLimitQty(req.criticalLimitQty());
                    item.setAvgUnitCost(req.avgUnitCost());
                    item.setIsActive(req.isActive() != null ? req.isActive() : true);
                    item = inventoryItems.saveAndFlush(item);

                    if (req.currentQty().compareTo(BigDecimal.ZERO) > 0) {
                        item.setCurrentQty(req.currentQty().setScale(3, RoundingMode.HALF_UP));
                        item = inventoryItems.saveAndFlush(item);
                        StockMovement m = new StockMovement(
                                item,
                                LocalDate.now(INDIA_ZONE),
                                StockMovementType.OPENING,
                                item.getCurrentQty(),
                                item.getAvgUnitCost(),
                                item.getCurrentQty(),
                                actor
                        );
                        m.setNotes("Opening stock balance");
                        stockMovements.saveAndFlush(m);
                    }

                    updateAlert(item);
                    return toItemDto(item);
                }
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public InventoryItemDto updateItem(Long id, UpdateItemRequest req, String username) {
        InventoryItem item = inventoryItems.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found with id: " + id));

        if (req.name() != null) {
            String name = req.name().trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Item name cannot be empty");
            }
            inventoryItems.findByName(name)
                    .filter(other -> !other.getId().equals(id))
                    .ifPresent(other -> {
                        throw new DuplicateResourceException("Inventory item with name '" + name + "' already exists");
                    });
            item.setName(name);
        }

        if (req.sku() != null) {
            String sku = req.sku().trim();
            String skuVal = sku.isEmpty() ? null : sku;
            if (skuVal != null) {
                inventoryItems.findBySku(skuVal)
                        .filter(other -> !other.getId().equals(id))
                        .ifPresent(other -> {
                            throw new DuplicateResourceException("Inventory item with SKU '" + skuVal + "' already exists");
                        });
            }
            item.setSku(skuVal);
        }

        if (req.unit() != null && req.unit() != item.getUnit()) {
            if (!stockMovements.findByInventoryItemIdOrderByRecordedAtDesc(id).isEmpty()) {
                throw new ConflictException("Cannot change unit of an item with recorded movements");
            }
            item.setUnit(req.unit());
        }

        if (req.minLimitQty() != null) {
            item.setMinLimitQty(req.minLimitQty());
        }
        if (req.criticalLimitQty() != null) {
            item.setCriticalLimitQty(req.criticalLimitQty());
        }
        if (item.getCriticalLimitQty().compareTo(item.getMinLimitQty()) > 0) {
            throw new IllegalArgumentException("Critical limit cannot exceed minimum limit");
        }

        if (req.isActive() != null) {
            item.setIsActive(req.isActive());
        }

        item = inventoryItems.saveAndFlush(item);
        updateAlert(item);
        return toItemDto(item);
    }

    @Transactional(readOnly = true)
    public List<StockPurchaseDto> getPurchases() {
        return stockPurchases.findAll(Sort.by(Sort.Direction.DESC, "businessDate", "id")).stream()
                .map(this::toPurchaseDto)
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public StockPurchaseDto createPurchase(CreatePurchaseRequest req, String username) {
        return sequenceSyncService.executeWithSequenceRecovery(
                List.of("stock_purchases", "stock_purchase_lines", "stock_movements", "notifications"),
                () -> {
                    if (req.lines().isEmpty()) {
                        throw new IllegalArgumentException("Purchase requires at least one line item");
                    }
                    User actor = getActor(username);
                    StockPurchase purchase = new StockPurchase(req.businessDate(), BigDecimal.ZERO, actor);
                    purchase.setPurchaseReference(req.purchaseReference());
                    purchase.setSupplierName(req.supplierName());
                    purchase.setNotes(req.notes());
                    purchase = stockPurchases.saveAndFlush(purchase);

                    BigDecimal totalAmount = BigDecimal.ZERO;
                    for (PurchaseLineRequest lineReq : req.lines()) {
                        InventoryItem item = inventoryItems.findByIdForUpdate(lineReq.inventoryItemId())
                                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found: " + lineReq.inventoryItemId()));

                        BigDecimal qty = lineReq.quantity().setScale(3, RoundingMode.HALF_UP);
                        BigDecimal cost = lineReq.unitCost().setScale(4, RoundingMode.HALF_UP);
                        BigDecimal lineTotal = qty.multiply(cost).setScale(2, RoundingMode.HALF_UP);
                        totalAmount = totalAmount.add(lineTotal);

                        StockPurchaseLine line = new StockPurchaseLine(purchase, item, qty, cost);
                        line.setLineTotal(lineTotal);
                        line = stockPurchaseLines.saveAndFlush(line);

                        BigDecimal currentQty = item.getCurrentQty();
                        BigDecimal currentAvgCost = item.getAvgUnitCost();
                        BigDecimal newQty = currentQty.add(qty).setScale(3, RoundingMode.HALF_UP);
                        BigDecimal newAvgCost;
                        if (newQty.compareTo(BigDecimal.ZERO) > 0) {
                            BigDecimal totalValue = currentQty.multiply(currentAvgCost).add(lineTotal);
                            newAvgCost = totalValue.divide(newQty, 4, RoundingMode.HALF_UP);
                        } else {
                            newAvgCost = cost;
                        }

                        item.setCurrentQty(newQty);
                        item.setAvgUnitCost(newAvgCost);
                        inventoryItems.saveAndFlush(item);

                        StockMovement movement = new StockMovement(
                                item,
                                req.businessDate(),
                                StockMovementType.PURCHASE,
                                qty,
                                cost,
                                newQty,
                                actor
                        );
                        movement.setPurchaseLine(line);
                        movement.setNotes(req.notes());
                        stockMovements.saveAndFlush(movement);

                        updateAlert(item);
                    }

                    purchase.setTotalAmount(totalAmount.setScale(2, RoundingMode.HALF_UP));
                    purchase = stockPurchases.saveAndFlush(purchase);
                    return toPurchaseDto(purchase);
                }
        );
    }

    @Transactional(readOnly = true)
    public List<StockDailyEntryDto> getDailyEntries() {
        return stockDailyEntries.findAll(Sort.by(Sort.Direction.DESC, "businessDate", "id")).stream()
                .map(this::toDailyEntryDto)
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public StockDailyEntryDto createDailyEntry(CreateDailyEntryRequest req, String username) {
        return sequenceSyncService.executeWithSequenceRecovery(
                List.of("stock_daily_entries", "stock_movements", "notifications"),
                () -> {
                    if (req.requestKey() != null && !req.requestKey().trim().isEmpty()) {
                        Optional<StockDailyEntry> existing = stockDailyEntries.findByRequestKey(req.requestKey().trim());
                        if (existing.isPresent()) {
                            return toDailyEntryDto(existing.get());
                        }
                    }

                    BigDecimal used = req.usedQty() != null ? req.usedQty().setScale(3, RoundingMode.HALF_UP) : BigDecimal.ZERO;
                    BigDecimal wasted = req.wastedQty() != null ? req.wastedQty().setScale(3, RoundingMode.HALF_UP) : BigDecimal.ZERO;
                    BigDecimal totalDeduction = used.add(wasted).setScale(3, RoundingMode.HALF_UP);
                    if (totalDeduction.compareTo(BigDecimal.ZERO) <= 0) {
                        throw new IllegalArgumentException("Daily entry requires positive used or wasted quantity");
                    }

                    InventoryItem item = inventoryItems.findByIdForUpdate(req.inventoryItemId())
                            .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found: " + req.inventoryItemId()));

                    if (item.getCurrentQty().compareTo(totalDeduction) < 0) {
                        throw new IllegalArgumentException("Insufficient stock for " + item.getName() +
                                ". Available: " + item.getCurrentQty() + ", Requested: " + totalDeduction);
                    }

                    User actor = getActor(username);
                    StockDailyEntry entry = new StockDailyEntry();
                    entry.setRequestKey(req.requestKey() != null && !req.requestKey().trim().isEmpty() ? req.requestKey().trim() : null);
                    entry.setBusinessDate(req.businessDate());
                    entry.setInventoryItem(item);
                    entry.setUsedQty(used);
                    entry.setWastedQty(wasted);
                    entry.setNotes(req.notes());
                    entry.setCreatedBy(actor);
                    entry = stockDailyEntries.saveAndFlush(entry);

                    if (used.compareTo(BigDecimal.ZERO) > 0) {
                        item.setCurrentQty(item.getCurrentQty().subtract(used).setScale(3, RoundingMode.HALF_UP));
                        StockMovement mUsed = new StockMovement(
                                item,
                                req.businessDate(),
                                StockMovementType.DAILY_USE,
                                used.negate(),
                                item.getAvgUnitCost(),
                                item.getCurrentQty(),
                                actor
                        );
                        mUsed.setDailyEntry(entry);
                        mUsed.setNotes(req.notes());
                        stockMovements.saveAndFlush(mUsed);
                    }

                    if (wasted.compareTo(BigDecimal.ZERO) > 0) {
                        item.setCurrentQty(item.getCurrentQty().subtract(wasted).setScale(3, RoundingMode.HALF_UP));
                        StockMovement mWasted = new StockMovement(
                                item,
                                req.businessDate(),
                                StockMovementType.WASTE,
                                wasted.negate(),
                                item.getAvgUnitCost(),
                                item.getCurrentQty(),
                                actor
                        );
                        mWasted.setDailyEntry(entry);
                        mWasted.setNotes(req.notes());
                        stockMovements.saveAndFlush(mWasted);
                    }

                    inventoryItems.saveAndFlush(item);
                    updateAlert(item);
                    return toDailyEntryDto(entry);
                }
        );
    }

    @Transactional(readOnly = true)
    public List<StockMovementDto> getMovements() {
        return stockMovements.findAll(Sort.by(Sort.Direction.DESC, "recordedAt", "id")).stream()
                .map(this::toMovementDto)
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public StockMovementDto createAdjustment(AdjustmentRequest req, String username) {
        return sequenceSyncService.executeWithSequenceRecovery(
                List.of("stock_movements", "notifications"),
                () -> {
                    InventoryItem item = inventoryItems.findByIdForUpdate(req.inventoryItemId())
                            .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found: " + req.inventoryItemId()));

                    BigDecimal qty = req.quantity().setScale(3, RoundingMode.HALF_UP);
                    BigDecimal delta;
                    if (req.movementType() == StockMovementType.ADJUSTMENT_OUT) {
                        delta = qty.negate();
                        if (item.getCurrentQty().compareTo(qty) < 0) {
                            throw new IllegalArgumentException("Insufficient stock to adjust out. Available: " + item.getCurrentQty());
                        }
                    } else if (req.movementType() == StockMovementType.ADJUSTMENT_IN) {
                        delta = qty;
                    } else {
                        throw new IllegalArgumentException("Adjustment movement type must be ADJUSTMENT_IN or ADJUSTMENT_OUT");
                    }

                    User actor = getActor(username);
                    BigDecimal balanceAfter = item.getCurrentQty().add(delta).setScale(3, RoundingMode.HALF_UP);
                    item.setCurrentQty(balanceAfter);
                    inventoryItems.saveAndFlush(item);

                    StockMovement movement = new StockMovement(
                            item,
                            req.businessDate(),
                            req.movementType(),
                            delta,
                            item.getAvgUnitCost(),
                            balanceAfter,
                            actor
                    );
                    movement.setNotes(req.notes());
                    movement = stockMovements.saveAndFlush(movement);

                    updateAlert(item);
                    return toMovementDto(movement);
                }
        );
    }

    public void updateAlert(InventoryItem item) {
        if (!Boolean.TRUE.equals(item.getIsActive())) {
            notifications.findByInventoryItemIdAndStatus(item.getId(), NotificationStatus.OPEN)
                    .ifPresent(n -> {
                        n.setStatus(NotificationStatus.RESOLVED);
                        n.setResolvedAt(LocalDateTime.now());
                        notifications.saveAndFlush(n);
                    });
            return;
        }

        NotificationSeverity severity;
        if (item.getCurrentQty().compareTo(item.getCriticalLimitQty()) <= 0) {
            severity = NotificationSeverity.CRITICAL;
        } else if (item.getCurrentQty().compareTo(item.getMinLimitQty()) <= 0) {
            severity = NotificationSeverity.WARNING;
        } else {
            severity = null;
        }

        Optional<Notification> existingOpt = notifications.findByInventoryItemIdAndStatus(item.getId(), NotificationStatus.OPEN);
        LocalDateTime now = LocalDateTime.now();
        if (severity == null) {
            existingOpt.ifPresent(n -> {
                n.setStatus(NotificationStatus.RESOLVED);
                n.setResolvedAt(now);
                notifications.saveAndFlush(n);
            });
        } else {
            String msg = item.getName() + " stock is " + severity.name().toLowerCase();
            if (existingOpt.isPresent()) {
                Notification n = existingOpt.get();
                if (n.getSeverity() != severity) {
                    n.setReadAt(null);
                    n.setReadBy(null);
                }
                n.setSeverity(severity);
                n.setTriggeredQty(item.getCurrentQty());
                n.setMessage(msg);
                n.setLastNotifiedAt(now);
                notifications.saveAndFlush(n);
            } else {
                Notification n = new Notification(item, severity, msg, item.getCurrentQty());
                notifications.saveAndFlush(n);
            }
        }
    }

    public InventoryItemDto toItemDto(InventoryItem i) {
        return new InventoryItemDto(
                i.getId(),
                i.getName(),
                i.getSku(),
                i.getUnit(),
                i.getCurrentQty(),
                i.getMinLimitQty(),
                i.getCriticalLimitQty(),
                i.getAvgUnitCost(),
                i.getIsActive(),
                i.getCreatedAt(),
                i.getUpdatedAt()
        );
    }

    public StockPurchaseDto toPurchaseDto(StockPurchase p) {
        List<PurchaseLineDto> lines = stockPurchaseLines.findByPurchaseId(p.getId()).stream()
                .map(l -> new PurchaseLineDto(
                        l.getId(),
                        p.getId(),
                        l.getInventoryItem().getId(),
                        l.getQuantity(),
                        l.getUnitCost(),
                        l.getLineTotal()
                ))
                .toList();

        return new StockPurchaseDto(
                p.getId(),
                p.getPurchaseReference(),
                p.getSupplierName(),
                p.getBusinessDate(),
                p.getTotalAmount(),
                p.getNotes(),
                p.getCreatedBy().getId(),
                p.getCreatedAt(),
                lines
        );
    }

    public StockDailyEntryDto toDailyEntryDto(StockDailyEntry e) {
        return new StockDailyEntryDto(
                e.getId(),
                e.getRequestKey(),
                e.getBusinessDate(),
                e.getInventoryItem().getId(),
                e.getUsedQty(),
                e.getWastedQty(),
                e.getNotes(),
                e.getCreatedBy().getId(),
                e.getPostedAt()
        );
    }

    public StockMovementDto toMovementDto(StockMovement m) {
        return new StockMovementDto(
                m.getId(),
                m.getInventoryItem().getId(),
                m.getBusinessDate(),
                m.getMovementType(),
                m.getQuantityDelta(),
                m.getCostPerUnitSnapshot(),
                m.getCostAmount(),
                m.getBalanceAfter(),
                m.getPurchaseLine() != null ? m.getPurchaseLine().getId() : null,
                m.getDailyEntry() != null ? m.getDailyEntry().getId() : null,
                m.getNotes(),
                m.getRecordedBy().getId(),
                m.getRecordedAt()
        );
    }
}
