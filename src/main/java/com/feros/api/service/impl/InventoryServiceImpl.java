package com.feros.api.service.impl;

import com.feros.api.util.TimeUtil;
import com.feros.api.dto.request.*;
import com.feros.api.dto.response.*;
import com.feros.api.entity.*;
import com.feros.api.entity.master.SparePart;
import com.feros.api.entity.VehicleServiceTask;
import com.feros.api.enums.ServicePartStatus;
import com.feros.api.enums.ServiceStatus;
import com.feros.api.enums.StockReferenceType;
import com.feros.api.enums.StockTransactionType;
import com.feros.api.exception.FerosException;
import com.feros.api.enums.NotificationType;
import com.feros.api.enums.RoleName;
import com.feros.api.repository.*;
import com.feros.api.service.InventoryService;
import com.feros.api.service.NotificationService;
import com.feros.api.service.NumberGeneratorService;
import com.feros.api.util.NumberUtil;
import com.feros.api.util.SecurityUtil;
import com.opencsv.CSVReader;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class InventoryServiceImpl implements InventoryService {

    private final SparePartRepository sparePartRepository;
    private final SparePartsInventoryRepository inventoryRepository;
    private final ServicePartRepository servicePartRepository;
    private final SparePartsTransactionRepository transactionRepository;
    private final VehicleServiceRepository vehicleServiceRepository;
    private final VehicleServiceTaskRepository vehicleServiceTaskRepository;
    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final TenantSettingsRepository tenantSettingsRepository;
    private final NotificationService notificationService;
    private final NumberGeneratorService numberGenerator;

    private Long getTenantId() {
        return SecurityUtil.getCurrentTenantId();
    }

    private Tenant getTenant() {
        return tenantRepository.findByIdAndIsActiveTrue(getTenantId())
                .orElseThrow(() -> new FerosException("Tenant not found", HttpStatus.NOT_FOUND));
    }

    private User getCurrentUser() {
        Long userId = SecurityUtil.getCurrentUserId();
        return userRepository.findById(userId)
                .orElseThrow(() -> new FerosException("User not found", HttpStatus.NOT_FOUND));
    }

    // ─── Spare Parts Master ───────────────────────────────────────────────────

    @Override
    @Transactional
    public SparePartResponse createSparePart(SparePartRequest request) {
        Tenant tenant = getTenant();
        String partNumber = numberGenerator.generateSequential(tenant.getId(), NumberUtil.Type.PART);
        SparePart part = SparePart.builder()
                .tenant(tenant)
                .name(request.getName())
                .partNumber(partNumber)
                .category(request.getCategory())
                .unit(request.getUnit())
                .minStockLevel(request.getMinStockLevel())
                .build();
        part = sparePartRepository.save(part);

        // Init inventory record at 0
        SparePartsInventory inv = SparePartsInventory.builder()
                .tenant(tenant)
                .sparePart(part)
                .quantity(BigDecimal.ZERO)
                .lastUpdated(TimeUtil.nowIst())
                .build();
        inventoryRepository.save(inv);

        return toSparePartResponse(part);
    }

    @Override
    @Transactional
    public SparePartResponse updateSparePart(Long id, SparePartRequest request) {
        SparePart part = sparePartRepository.findByIdAndTenantIdAndIsActiveTrue(id, getTenantId())
                .orElseThrow(() -> new FerosException("Spare part not found", HttpStatus.NOT_FOUND));
        part.setName(request.getName());
        part.setCategory(request.getCategory());
        part.setUnit(request.getUnit());
        part.setMinStockLevel(request.getMinStockLevel());
        return toSparePartResponse(sparePartRepository.save(part));
    }

    @Override
    public SparePartResponse getSparePart(Long id) {
        return toSparePartResponse(
                sparePartRepository.findByIdAndTenantIdAndIsActiveTrue(id, getTenantId())
                        .orElseThrow(() -> new FerosException("Spare part not found", HttpStatus.NOT_FOUND))
        );
    }

    @Override
    public List<SparePartResponse> getAllSpareParts() {
        return sparePartRepository.findByTenantIdAndIsActiveTrueOrderByNameAsc(getTenantId())
                .stream().map(this::toSparePartResponse).toList();
    }

    @Override
    @Transactional
    public void deleteSparePart(Long id) {
        SparePart part = sparePartRepository.findByIdAndTenantIdAndIsActiveTrue(id, getTenantId())
                .orElseThrow(() -> new FerosException("Spare part not found", HttpStatus.NOT_FOUND));
        part.setIsActive(false);
        sparePartRepository.save(part);
    }

    // ─── Stock ────────────────────────────────────────────────────────────────

    @Override
    public List<StockItemResponse> getStock() {
        return inventoryRepository.findByTenantIdOrderBySparePartNameAsc(getTenantId())
                .stream().map(this::toStockItemResponse).toList();
    }

    @Override
    @Transactional
    public void stockIn(StockInRequest request) {
        Long tenantId = getTenantId();
        Tenant tenant = getTenant();
        User user = getCurrentUser();

        SparePart part = sparePartRepository.findByIdAndTenantIdAndIsActiveTrue(request.getSparePartId(), tenantId)
                .orElseThrow(() -> new FerosException("Spare part not found", HttpStatus.NOT_FOUND));

        // Update inventory balance
        SparePartsInventory inv = inventoryRepository.findByTenantIdAndSparePartId(tenantId, part.getId())
                .orElseGet(() -> SparePartsInventory.builder().tenant(tenant).sparePart(part).quantity(BigDecimal.ZERO).build());
        inv.setQuantity(inv.getQuantity().add(request.getQuantity()));
        inv.setLastUpdated(TimeUtil.nowIst());
        inventoryRepository.save(inv);

        // Record transaction
        BigDecimal unitCost = request.getUnitCost() != null ? request.getUnitCost() : BigDecimal.ZERO;
        BigDecimal totalCost = unitCost.multiply(request.getQuantity());
        SparePartsTransaction tx = SparePartsTransaction.builder()
                .tenant(tenant)
                .sparePart(part)
                .transactionType(StockTransactionType.IN)
                .quantity(request.getQuantity())
                .unitCost(unitCost)
                .totalCost(totalCost)
                .referenceType(StockReferenceType.PURCHASE)
                .supplierName(request.getSupplierName())
                .invoiceNo(request.getInvoiceNo())
                .invoiceDate(request.getInvoiceDate())
                .notes(request.getNotes())
                .createdBy(user)
                .build();
        transactionRepository.save(tx);
    }

    @Override
    @Transactional
    public void editStockIn(Long transactionId, StockInEditRequest request) {
        Long tenantId = getTenantId();

        SparePartsTransaction tx = transactionRepository.findByIdAndTenantId(transactionId, tenantId)
                .orElseThrow(() -> new FerosException("Stock entry not found", HttpStatus.NOT_FOUND));

        if (tx.getTransactionType() != StockTransactionType.IN
                || tx.getReferenceType() != StockReferenceType.PURCHASE) {
            throw new FerosException("Only purchase stock-in entries can be edited", HttpStatus.BAD_REQUEST);
        }

        // Reconcile the running balance by the quantity delta (balance is stored, not derived)
        SparePartsInventory inv = inventoryRepository.findByTenantIdAndSparePartId(tenantId, tx.getSparePart().getId())
                .orElseThrow(() -> new FerosException("Stock record not found for this part", HttpStatus.NOT_FOUND));
        BigDecimal delta = request.getQuantity().subtract(tx.getQuantity());
        BigDecimal newBalance = inv.getQuantity().add(delta);
        if (newBalance.signum() < 0) {
            throw new FerosException("Cannot reduce quantity below what has already been issued/consumed. "
                    + "Current on-hand " + inv.getQuantity() + " would become " + newBalance + ".",
                    HttpStatus.BAD_REQUEST);
        }
        inv.setQuantity(newBalance);
        inv.setLastUpdated(TimeUtil.nowIst());
        inventoryRepository.save(inv);

        BigDecimal unitCost = request.getUnitCost() != null ? request.getUnitCost() : BigDecimal.ZERO;
        tx.setQuantity(request.getQuantity());
        tx.setUnitCost(unitCost);
        tx.setTotalCost(unitCost.multiply(request.getQuantity()));
        tx.setSupplierName(request.getSupplierName());
        tx.setInvoiceNo(request.getInvoiceNo());
        tx.setInvoiceDate(request.getInvoiceDate());
        if (request.getReceivedDate() != null) {
            tx.setCreatedAt(request.getReceivedDate().atStartOfDay());
        }
        tx.setNotes(request.getNotes());
        transactionRepository.save(tx);
    }

    @Override
    @Transactional
    public void adjustStock(Long sparePartId, StockAdjustRequest request) {
        Long tenantId = getTenantId();
        Tenant tenant = getTenant();
        User user = getCurrentUser();

        SparePart part = sparePartRepository.findByIdAndTenantIdAndIsActiveTrue(sparePartId, tenantId)
                .orElseThrow(() -> new FerosException("Spare part not found", HttpStatus.NOT_FOUND));

        SparePartsInventory inv = inventoryRepository.findByTenantIdAndSparePartId(tenantId, part.getId())
                .orElseGet(() -> SparePartsInventory.builder().tenant(tenant).sparePart(part).quantity(BigDecimal.ZERO).build());

        BigDecimal oldQty = inv.getQuantity();
        BigDecimal newQty = request.getNewQuantity();
        BigDecimal delta = newQty.subtract(oldQty);

        inv.setQuantity(newQty);
        inv.setLastUpdated(TimeUtil.nowIst());
        inventoryRepository.save(inv);

        // Audit trail — record the correction as an ADJUSTMENT (never silently mutate)
        BigDecimal unitCost = request.getUnitCost() != null ? request.getUnitCost() : BigDecimal.ZERO;
        SparePartsTransaction tx = SparePartsTransaction.builder()
                .tenant(tenant)
                .sparePart(part)
                .transactionType(delta.signum() >= 0 ? StockTransactionType.IN : StockTransactionType.OUT)
                .quantity(delta.abs())
                .unitCost(unitCost)
                .totalCost(unitCost.multiply(delta.abs()))
                .referenceType(StockReferenceType.ADJUSTMENT)
                .notes("Admin adjustment: " + oldQty + " → " + newQty
                        + (request.getReason() != null ? " — " + request.getReason() : ""))
                .createdBy(user)
                .build();
        transactionRepository.save(tx);
    }

    @Override
    @Transactional
    public void stockOut(StockOutRequest request) {
        Long tenantId = getTenantId();
        Tenant tenant = getTenant();
        User user = getCurrentUser();

        SparePart part = sparePartRepository.findByIdAndTenantIdAndIsActiveTrue(request.getSparePartId(), tenantId)
                .orElseThrow(() -> new FerosException("Spare part not found", HttpStatus.NOT_FOUND));

        SparePartsInventory inv = inventoryRepository.findByTenantIdAndSparePartId(tenantId, part.getId())
                .orElseThrow(() -> new FerosException("No inventory record found", HttpStatus.NOT_FOUND));

        if (inv.getQuantity().compareTo(request.getQuantity()) < 0)
            throw new FerosException("Insufficient stock. Available: " + inv.getQuantity(), HttpStatus.BAD_REQUEST);

        inv.setQuantity(inv.getQuantity().subtract(request.getQuantity()));
        inv.setLastUpdated(TimeUtil.nowIst());
        inventoryRepository.save(inv);

        // Notify STORE_KEEPER + ADMIN if stock is at or below minimum level
        if (inv.getQuantity().compareTo(BigDecimal.valueOf(part.getMinStockLevel())) <= 0) {
            notificationService.sendToRoles(tenant,
                    java.util.Arrays.asList(RoleName.STORE_KEEPER, RoleName.ADMIN),
                    NotificationType.LOW_STOCK,
                    "Low Stock Alert",
                    part.getName() + " is low on stock. Current: "
                            + inv.getQuantity() + ", Min: " + part.getMinStockLevel());
        }

        boolean isDamage = "DAMAGE".equalsIgnoreCase(request.getType());
        SparePartsTransaction tx = SparePartsTransaction.builder()
                .tenant(tenant)
                .sparePart(part)
                .transactionType(isDamage ? StockTransactionType.DAMAGE : StockTransactionType.OUT)
                .quantity(request.getQuantity())
                .unitCost(java.math.BigDecimal.ZERO)
                .totalCost(java.math.BigDecimal.ZERO)
                .referenceType(isDamage ? StockReferenceType.DAMAGE : StockReferenceType.ADJUSTMENT)
                .notes(request.getNotes())
                .createdBy(user)
                .build();
        transactionRepository.save(tx);
    }

    // ─── Service Parts ────────────────────────────────────────────────────────

    // Unit cost for a part being issued to a service: last PURCHASE price first (truest acquisition
    // cost), else the latest transaction carrying any real price (opening stock / adjustment / prior
    // issue). Only ₹0 when the part has genuinely never been priced anywhere — stops silent ₹0 issues
    // where stock arrived via adjustment/opening balance instead of a PURCHASE.
    private BigDecimal resolveUnitCost(Long tenantId, Long sparePartId) {
        return transactionRepository
                .findTopByTenantIdAndSparePartIdAndReferenceTypeOrderByCreatedAtDesc(
                        tenantId, sparePartId, StockReferenceType.PURCHASE)
                .map(SparePartsTransaction::getUnitCost)
                .filter(c -> c.compareTo(BigDecimal.ZERO) > 0)
                .or(() -> transactionRepository
                        .findTopByTenantIdAndSparePartIdAndUnitCostGreaterThanOrderByCreatedAtDesc(
                                tenantId, sparePartId, BigDecimal.ZERO)
                        .map(SparePartsTransaction::getUnitCost))
                .orElse(BigDecimal.ZERO);
    }

    @Override
    @Transactional
    public ServicePartResponse requestPart(Long serviceId, ServicePartRequest request) {
        Long tenantId = getTenantId();
        User user = getCurrentUser();

        VehicleService service = vehicleServiceRepository.findByIdAndTenantIdAndIsActiveTrue(serviceId, tenantId)
                .orElseThrow(() -> new FerosException("Service record not found", HttpStatus.NOT_FOUND));

        if (service.getStatus() != ServiceStatus.IN_PROGRESS)
            throw new FerosException("Parts can only be requested for IN_PROGRESS services", HttpStatus.BAD_REQUEST);

        SparePart part = sparePartRepository.findByIdAndTenantIdAndIsActiveTrue(request.getSparePartId(), tenantId)
                .orElseThrow(() -> new FerosException("Spare part not found", HttpStatus.NOT_FOUND));

        // Resolve optional task linkage
        VehicleServiceTask serviceTask = null;
        if (request.getTaskId() != null) {
            serviceTask = vehicleServiceTaskRepository.findById(request.getTaskId())
                    .filter(t -> t.getService().getId().equals(serviceId))
                    .orElseThrow(() -> new FerosException("Task not found on this service", HttpStatus.BAD_REQUEST));
        }
        final VehicleServiceTask resolvedTask = serviceTask;

        // If requireSparePartApproval = true → await STORE_KEEPER; false/null → auto-approve
        com.feros.api.entity.master.TenantSettings settings =
                tenantSettingsRepository.findByTenantId(tenantId).orElse(null);
        boolean autoApprove = settings == null || !Boolean.TRUE.equals(settings.getRequireSparePartApproval());

        if (autoApprove) {
            SparePartsInventory inv = inventoryRepository
                    .findByTenantIdAndSparePartId(tenantId, part.getId())
                    .orElseThrow(() -> new FerosException("No inventory record found for this part", HttpStatus.NOT_FOUND));

            ServicePart sp = ServicePart.builder()
                    .service(service)
                    .serviceTask(resolvedTask)
                    .sparePart(part)
                    .quantityRequested(request.getQuantityRequested())
                    .quantityApproved(request.getQuantityRequested())
                    .status(ServicePartStatus.APPROVED)
                    .requestedBy(user)
                    .approvedBy(user)
                    .approvedAt(com.feros.api.util.TimeUtil.nowIst())
                    .build();
            sp = servicePartRepository.save(sp);

            // Deduct stock
            if (inv.getQuantity().compareTo(request.getQuantityRequested()) < 0) {
                throw new FerosException(
                        "Insufficient stock. Only " + inv.getQuantity() + " " + part.getName()
                                + " available. Enter a quantity \u2264 " + inv.getQuantity() + " or reject this request.",
                        HttpStatus.BAD_REQUEST);
            }
            inv.setQuantity(inv.getQuantity().subtract(request.getQuantityRequested()));
            inv.setLastUpdated(com.feros.api.util.TimeUtil.nowIst());
            inventoryRepository.save(inv);

            // Record OUT transaction — use last purchase price as unit cost
            BigDecimal unitCostAuto = resolveUnitCost(tenantId, part.getId());
            BigDecimal totalCostAuto = unitCostAuto.multiply(request.getQuantityRequested());
            SparePartsTransaction tx = SparePartsTransaction.builder()
                    .tenant(service.getTenant())
                    .sparePart(part)
                    .transactionType(StockTransactionType.OUT)
                    .quantity(request.getQuantityRequested())
                    .unitCost(unitCostAuto)
                    .totalCost(totalCostAuto)
                    .referenceType(StockReferenceType.SERVICE)
                    .servicePart(sp)
                    .notes("Auto-approved for service " + service.getServiceNumber())
                    .createdBy(user)
                    .build();
            transactionRepository.save(tx);

            return toServicePartResponse(sp);
        }

        // Standard flow — create as REQUESTED, await STORE_KEEPER approval
        ServicePart sp = ServicePart.builder()
                .service(service)
                .serviceTask(resolvedTask)
                .sparePart(part)
                .quantityRequested(request.getQuantityRequested())
                .status(ServicePartStatus.REQUESTED)
                .requestedBy(user)
                .build();

        ServicePart saved = servicePartRepository.save(sp);

        // Notify STORE_KEEPER + SERVICE_MANAGER of the new part request
        notificationService.sendToRoles(getTenant(),
                java.util.Arrays.asList(RoleName.STORE_KEEPER, RoleName.SERVICE_MANAGER),
                NotificationType.PART_REQUESTED,
                "Part Requested",
                user.getName() + " requested " + request.getQuantityRequested() + "x " + part.getName()
                        + " for service #" + service.getId(),
                java.util.Map.of("type", "PART_REQUEST"));

        return toServicePartResponse(saved);
    }

    @Override
    @Transactional
    public ServicePartResponse approvePart(Long servicePartId, ServicePartApprovalRequest request) {
        Long tenantId = getTenantId();
        User approver = getCurrentUser();

        ServicePart sp = servicePartRepository.findByIdAndService_TenantId(servicePartId, tenantId)
                .orElseThrow(() -> new FerosException("Service part request not found", HttpStatus.NOT_FOUND));

        if (sp.getStatus() != ServicePartStatus.REQUESTED)
            throw new FerosException("Only REQUESTED parts can be approved/rejected", HttpStatus.BAD_REQUEST);

        if (request.getStatus() == ServicePartStatus.APPROVED) {
            // Fall back to the requested qty when the client omits OR sends 0/negative — approving a
            // part can't mean "zero of it". Guards the web/mobile form default that sent 0 and zeroed
            // out both stock deduction and service cost.
            BigDecimal qtyApproved = request.getQuantityApproved() != null
                    && request.getQuantityApproved().compareTo(BigDecimal.ZERO) > 0
                    ? request.getQuantityApproved()
                    : sp.getQuantityRequested();

            // Check stock
            SparePartsInventory inv = inventoryRepository
                    .findByTenantIdAndSparePartId(tenantId, sp.getSparePart().getId())
                    .orElseThrow(() -> new FerosException("No inventory record found for this part", HttpStatus.NOT_FOUND));

            if (inv.getQuantity().compareTo(qtyApproved) < 0) {
                throw new FerosException(
                        "Insufficient stock. Only " + inv.getQuantity() + " " + sp.getSparePart().getName()
                                + " available. Enter a quantity \u2264 " + inv.getQuantity() + " or reject this request.",
                        HttpStatus.BAD_REQUEST);
            }

            sp.setStatus(ServicePartStatus.APPROVED);
            sp.setQuantityApproved(qtyApproved);
            sp.setApprovedBy(approver);
            sp.setApprovedAt(TimeUtil.nowIst());

            // Deduct stock
            inv.setQuantity(inv.getQuantity().subtract(qtyApproved));
            inv.setLastUpdated(TimeUtil.nowIst());
            inventoryRepository.save(inv);

            // Record OUT transaction — use last purchase price as unit cost
            BigDecimal unitCostApproved = resolveUnitCost(tenantId, sp.getSparePart().getId());
            BigDecimal totalCostApproved = unitCostApproved.multiply(qtyApproved);
            SparePartsTransaction tx = SparePartsTransaction.builder()
                    .tenant(sp.getService().getTenant())
                    .sparePart(sp.getSparePart())
                    .transactionType(StockTransactionType.OUT)
                    .quantity(qtyApproved)
                    .unitCost(unitCostApproved)
                    .totalCost(totalCostApproved)
                    .referenceType(StockReferenceType.SERVICE)
                    .servicePart(sp)
                    .notes("Used in service: " + sp.getService().getServiceNumber())
                    .createdBy(approver)
                    .build();
            transactionRepository.save(tx);

            // Notify STORE_KEEPER + ADMIN if stock is at or below minimum level
            if (inv.getQuantity().compareTo(BigDecimal.valueOf(sp.getSparePart().getMinStockLevel())) <= 0) {
                notificationService.sendToRoles(sp.getService().getTenant(),
                        java.util.Arrays.asList(RoleName.STORE_KEEPER, RoleName.ADMIN),
                        NotificationType.LOW_STOCK,
                        "Low Stock Alert",
                        sp.getSparePart().getName() + " is low on stock. Current: "
                                + inv.getQuantity() + ", Min: " + sp.getSparePart().getMinStockLevel());
            }

        } else if (request.getStatus() == ServicePartStatus.REJECTED) {
            if (request.getRejectionReason() == null || request.getRejectionReason().isBlank())
                throw new FerosException("Rejection reason is required", HttpStatus.BAD_REQUEST);
            sp.setStatus(ServicePartStatus.REJECTED);
            sp.setRejectionReason(request.getRejectionReason());
            sp.setApprovedBy(approver);
            sp.setApprovedAt(TimeUtil.nowIst());
        } else {
            throw new FerosException("Status must be APPROVED or REJECTED", HttpStatus.BAD_REQUEST);
        }

        ServicePart saved = servicePartRepository.save(sp);

        // Notify the requester of the outcome
        if (saved.getStatus() == ServicePartStatus.APPROVED) {
            notificationService.sendToUser(saved.getService().getTenant(), saved.getRequestedBy(),
                    NotificationType.PART_APPROVED,
                    "Part Request Approved",
                    saved.getQuantityApproved() + "x " + saved.getSparePart().getName()
                            + " approved for service #" + saved.getService().getServiceNumber());
            notificationService.sendToRoles(saved.getService().getTenant(),
                    java.util.Arrays.asList(RoleName.SERVICE_MANAGER),
                    NotificationType.PART_APPROVED,
                    "Part Ready — " + saved.getService().getVehicle().getRegistrationNumber(),
                    saved.getQuantityApproved() + "x " + saved.getSparePart().getName()
                            + " approved for service #" + saved.getService().getServiceNumber() + ". Technician can proceed.",
                    java.util.Map.of("type", "SERVICE_COMPLETE"));
        } else if (saved.getStatus() == ServicePartStatus.REJECTED) {
            notificationService.sendToUser(saved.getService().getTenant(), saved.getRequestedBy(),
                    NotificationType.PART_REJECTED,
                    "Part Request Rejected",
                    saved.getSparePart().getName() + " request rejected for service #"
                            + saved.getService().getServiceNumber() + ": " + saved.getRejectionReason());
            notificationService.sendToRoles(saved.getService().getTenant(),
                    java.util.Arrays.asList(RoleName.SERVICE_MANAGER),
                    NotificationType.PART_REJECTED,
                    "Part Rejected — " + saved.getService().getVehicle().getRegistrationNumber(),
                    saved.getSparePart().getName() + " request rejected for service #"
                            + saved.getService().getServiceNumber() + ". Reason: " + saved.getRejectionReason(),
                    java.util.Map.of("type", "SERVICE_COMPLETE"));
        }

        return toServicePartResponse(saved);
    }

    @Override
    @Transactional
    public void removeServicePart(Long servicePartId) {
        Long tenantId = getTenantId();
        ServicePart sp = servicePartRepository.findByIdAndService_TenantId(servicePartId, tenantId)
                .orElseThrow(() -> new FerosException("Service part request not found", HttpStatus.NOT_FOUND));

        if (sp.getStatus() == ServicePartStatus.APPROVED)
            throw new FerosException("Approved parts cannot be removed. Contact admin.", HttpStatus.BAD_REQUEST);

        if (sp.getService().getStatus() != ServiceStatus.IN_PROGRESS)
            throw new FerosException("Parts can only be removed from IN_PROGRESS services", HttpStatus.BAD_REQUEST);

        servicePartRepository.delete(sp);
    }

    @Override
    public List<ServicePartResponse> getPartsForService(Long serviceId) {
        return servicePartRepository.findByServiceIdOrderByCreatedAtDesc(serviceId)
                .stream().map(this::toServicePartResponse).toList();
    }

    @Override
    public List<ServicePartResponse> getPartsForTask(Long taskId) {
        return servicePartRepository.findByServiceTaskIdOrderByCreatedAtDesc(taskId)
                .stream().map(this::toServicePartResponse).toList();
    }

    @Override
    public List<ServicePartResponse> getPendingRequests() {
        return servicePartRepository
                .findByService_TenantIdAndStatusOrderByCreatedAtDesc(getTenantId(), ServicePartStatus.REQUESTED)
                .stream().map(this::toServicePartResponse).toList();
    }

    @Override
    public List<ServicePartResponse> getAllRequests() {
        return servicePartRepository
                .findByService_TenantIdOrderByCreatedAtDesc(getTenantId())
                .stream().map(this::toServicePartResponse).toList();
    }

    // ─── Transactions ─────────────────────────────────────────────────────────

    @Override
    public List<SparePartsTransactionResponse> getTransactions() {
        return transactionRepository.findByTenantIdOrderByCreatedAtDesc(getTenantId())
                .stream().map(this::toTransactionResponse).toList();
    }

    @Override
    public List<SparePartsTransactionResponse> getTransactionsByPart(Long sparePartId) {
        return transactionRepository.findByTenantIdAndSparePartIdOrderByCreatedAtDesc(getTenantId(), sparePartId)
                .stream().map(this::toTransactionResponse).toList();
    }

    // ─── Bulk Uploads ─────────────────────────────────────────────────────────

    @Override
    @Transactional
    public BulkInvoiceStockInResponse bulkInvoiceStockIn(BulkInvoiceStockInRequest request) {
        Long tenantId = getTenantId();
        Tenant tenant = getTenant();
        User user = getCurrentUser();

        List<BulkInvoiceStockInResponse.SavedItem> saved = new ArrayList<>();
        List<BulkInvoiceStockInResponse.FailedItem> failed = new ArrayList<>();

        List<BulkInvoiceStockInRequest.LineItem> items = request.getItems();
        for (int i = 0; i < items.size(); i++) {
            BulkInvoiceStockInRequest.LineItem item = items.get(i);
            int lineIndex = i + 1;
            try {
                SparePart part = sparePartRepository.findByIdAndTenantIdAndIsActiveTrue(item.getSparePartId(), tenantId)
                        .orElseThrow(() -> new FerosException("Spare part not found", HttpStatus.NOT_FOUND));

                SparePartsInventory inv = inventoryRepository.findByTenantIdAndSparePartId(tenantId, part.getId())
                        .orElseGet(() -> SparePartsInventory.builder().tenant(tenant).sparePart(part).quantity(BigDecimal.ZERO).build());
                inv.setQuantity(inv.getQuantity().add(item.getQuantity()));
                inv.setLastUpdated(TimeUtil.nowIst());
                inventoryRepository.save(inv);

                BigDecimal unitCost = item.getUnitCost() != null ? item.getUnitCost() : BigDecimal.ZERO;
                BigDecimal totalCost = unitCost.multiply(item.getQuantity());

                String combinedNotes = Stream.of(request.getNotes(), item.getItemNotes())
                        .filter(s -> s != null && !s.isBlank())
                        .collect(Collectors.joining(" | "));

                LocalDateTime txDateTime = request.getReceivedDate() != null
                        ? request.getReceivedDate().atStartOfDay()
                        : null; // null → @PrePersist sets to now

                SparePartsTransaction tx = SparePartsTransaction.builder()
                        .tenant(tenant).sparePart(part)
                        .transactionType(StockTransactionType.IN).quantity(item.getQuantity())
                        .unitCost(unitCost).totalCost(totalCost)
                        .referenceType(StockReferenceType.PURCHASE)
                        .supplierName(request.getSupplierName())
                        .invoiceNo(request.getInvoiceNo())
                        .invoiceDate(request.getInvoiceDate())
                        .notes(combinedNotes.isBlank() ? null : combinedNotes)
                        .createdAt(txDateTime)
                        .createdBy(user)
                        .build();
                transactionRepository.save(tx);

                saved.add(BulkInvoiceStockInResponse.SavedItem.builder()
                        .sparePartId(part.getId()).partName(part.getName()).quantity(item.getQuantity())
                        .build());
            } catch (Exception e) {
                failed.add(BulkInvoiceStockInResponse.FailedItem.builder()
                        .lineIndex(lineIndex).sparePartId(item.getSparePartId())
                        .reason(e.getMessage()).build());
            }
        }

        return BulkInvoiceStockInResponse.builder()
                .totalItems(items.size())
                .savedCount(saved.size())
                .failedCount(failed.size())
                .saved(saved).failed(failed)
                .build();
    }

    @Override
    @Transactional
    public BulkTenantUploadResponse bulkUploadSpareParts(MultipartFile file) {
        int successCount = 0, failureCount = 0, rowNum = 1;
        List<String> errors = new ArrayList<>();
        Tenant tenant = getTenant();

        try (CSVReader csv = new CSVReader(new InputStreamReader(file.getInputStream()))) {
            csv.readNext(); // skip header: name,partNumber,category,unit,minStockLevel
            String[] row;
            while ((row = csv.readNext()) != null) {
                rowNum++;
                try {
                    if (row.length < 1 || row[0].isBlank()) {
                        errors.add("Row " + rowNum + ": Name is required"); failureCount++; continue;
                    }
                    String name     = row[0].trim();
                    String category = row.length > 1 ? row[1].trim() : "";
                    String unit     = row.length > 2 && !row[2].isBlank() ? row[2].trim() : "Pieces";
                    int minStock    = 0;
                    if (row.length > 3 && !row[3].isBlank()) {
                        try { minStock = Integer.parseInt(row[3].trim()); }
                        catch (NumberFormatException e) { errors.add("Row " + rowNum + ": Invalid min stock level"); failureCount++; continue; }
                    }
                    String partNumber = numberGenerator.generateSequential(tenant.getId(), NumberUtil.Type.PART);
                    SparePart part = SparePart.builder()
                            .tenant(tenant).name(name)
                            .partNumber(partNumber)
                            .category(category.isBlank() ? null : category)
                            .unit(unit).minStockLevel(minStock).build();
                    part = sparePartRepository.save(part);

                    SparePartsInventory inv = SparePartsInventory.builder()
                            .tenant(tenant).sparePart(part).quantity(BigDecimal.ZERO).lastUpdated(TimeUtil.nowIst()).build();
                    inventoryRepository.save(inv);
                    successCount++;
                } catch (Exception e) {
                    errors.add("Row " + rowNum + ": " + e.getMessage()); failureCount++;
                }
            }
        } catch (Exception e) {
            throw new FerosException("Failed to parse CSV: " + e.getMessage(), HttpStatus.BAD_REQUEST);
        }
        return BulkTenantUploadResponse.builder()
                .totalRows(rowNum - 1).successCount(successCount).failureCount(failureCount).errors(errors).build();
    }

    @Override
    @Transactional
    public BulkTenantUploadResponse bulkUploadStockIn(MultipartFile file) {
        int successCount = 0, failureCount = 0, rowNum = 1;
        List<String> errors = new ArrayList<>();
        Long tenantId = getTenantId();
        Tenant tenant = getTenant();
        User user = getCurrentUser();

        try (CSVReader csv = new CSVReader(new InputStreamReader(file.getInputStream()))) {
            csv.readNext(); // skip header: partName,quantity,unitCost,supplierName,notes
            String[] row;
            while ((row = csv.readNext()) != null) {
                rowNum++;
                try {
                    if (row.length < 2 || row[0].isBlank()) {
                        errors.add("Row " + rowNum + ": Part name is required"); failureCount++; continue;
                    }
                    String partName = row[0].trim();
                    BigDecimal qty;
                    try { qty = new BigDecimal(row[1].trim()); if (qty.compareTo(BigDecimal.ZERO) <= 0) throw new NumberFormatException(); }
                    catch (NumberFormatException e) { errors.add("Row " + rowNum + ": Invalid quantity"); failureCount++; continue; }

                    List<SparePart> matches = sparePartRepository.findByTenantIdAndIsActiveTrueOrderByNameAsc(tenantId)
                            .stream().filter(p -> p.getName().equalsIgnoreCase(partName)).toList();
                    if (matches.isEmpty()) {
                        errors.add("Row " + rowNum + ": Spare part '" + partName + "' not found"); failureCount++; continue;
                    }
                    SparePart part = matches.get(0);

                    BigDecimal unitCost = BigDecimal.ZERO;
                    if (row.length > 2 && !row[2].isBlank()) {
                        try { unitCost = new BigDecimal(row[2].trim()); }
                        catch (NumberFormatException e) { errors.add("Row " + rowNum + ": Invalid unit cost"); failureCount++; continue; }
                    }
                    String supplierName = row.length > 3 && !row[3].isBlank() ? row[3].trim() : null;
                    String notes        = row.length > 4 && !row[4].isBlank() ? row[4].trim() : null;

                    SparePartsInventory inv = inventoryRepository.findByTenantIdAndSparePartId(tenantId, part.getId())
                            .orElseGet(() -> SparePartsInventory.builder().tenant(tenant).sparePart(part).quantity(BigDecimal.ZERO).build());
                    inv.setQuantity(inv.getQuantity().add(qty));
                    inv.setLastUpdated(TimeUtil.nowIst());
                    inventoryRepository.save(inv);

                    transactionRepository.save(SparePartsTransaction.builder()
                            .tenant(tenant).sparePart(part)
                            .transactionType(StockTransactionType.IN).quantity(qty)
                            .unitCost(unitCost).totalCost(unitCost.multiply(qty))
                            .referenceType(StockReferenceType.PURCHASE)
                            .supplierName(supplierName).notes(notes).createdBy(user).build());
                    successCount++;
                } catch (Exception e) {
                    errors.add("Row " + rowNum + ": " + e.getMessage()); failureCount++;
                }
            }
        } catch (Exception e) {
            throw new FerosException("Failed to parse CSV: " + e.getMessage(), HttpStatus.BAD_REQUEST);
        }
        return BulkTenantUploadResponse.builder()
                .totalRows(rowNum - 1).successCount(successCount).failureCount(failureCount).errors(errors).build();
    }

    // ─── Mappers ──────────────────────────────────────────────────────────────

    private SparePartResponse toSparePartResponse(SparePart p) {
        return SparePartResponse.builder()
                .id(p.getId())
                .tenantId(p.getTenant().getId())
                .name(p.getName())
                .partNumber(p.getPartNumber())
                .category(p.getCategory())
                .unit(p.getUnit())
                .minStockLevel(p.getMinStockLevel())
                .isActive(p.getIsActive())
                .createdAt(p.getCreatedAt())
                .updatedAt(p.getUpdatedAt())
                .build();
    }

    private StockItemResponse toStockItemResponse(SparePartsInventory inv) {
        SparePart p = inv.getSparePart();
        BigDecimal lastUnitCost = transactionRepository
                .findTopByTenantIdAndSparePartIdAndReferenceTypeOrderByCreatedAtDesc(
                        inv.getTenant().getId(), p.getId(), StockReferenceType.PURCHASE)
                .map(SparePartsTransaction::getUnitCost)
                .orElse(null);
        return StockItemResponse.builder()
                .inventoryId(inv.getId())
                .sparePartId(p.getId())
                .partName(p.getName())
                .partNumber(p.getPartNumber())
                .category(p.getCategory())
                .unit(p.getUnit())
                .quantity(inv.getQuantity())
                .minStockLevel(p.getMinStockLevel())
                .isLowStock(inv.getQuantity().compareTo(BigDecimal.valueOf(p.getMinStockLevel())) <= 0)
                .lastUnitCost(lastUnitCost)
                .build();
    }

    private ServicePartResponse toServicePartResponse(ServicePart sp) {
        VehicleService svc = sp.getService();
        VehicleServiceTask task = sp.getServiceTask();
        String taskDisplayName = null;
        if (task != null) {
            taskDisplayName = task.getTaskType() != null ? task.getTaskType().getName() : task.getCustomName();
        }
        BigDecimal availableStock = inventoryRepository
                .findByTenantIdAndSparePartId(svc.getTenant().getId(), sp.getSparePart().getId())
                .map(SparePartsInventory::getQuantity)
                .orElse(BigDecimal.ZERO);
        return ServicePartResponse.builder()
                .id(sp.getId())
                .serviceId(svc.getId())
                .serviceNumber(svc.getServiceNumber())
                .vehicleRegistrationNumber(svc.getVehicle().getRegistrationNumber())
                .sparePartId(sp.getSparePart().getId())
                .partName(sp.getSparePart().getName())
                .partNumber(sp.getSparePart().getPartNumber())
                .unit(sp.getSparePart().getUnit())
                .quantityRequested(sp.getQuantityRequested())
                .quantityApproved(sp.getQuantityApproved())
                .status(sp.getStatus())
                .rejectionReason(sp.getRejectionReason())
                .taskId(task != null ? task.getId() : null)
                .taskDisplayName(taskDisplayName)
                .requestedById(sp.getRequestedBy().getId())
                .requestedByName(sp.getRequestedBy().getName())
                .approvedById(sp.getApprovedBy() != null ? sp.getApprovedBy().getId() : null)
                .approvedByName(sp.getApprovedBy() != null ? sp.getApprovedBy().getName() : null)
                .approvedAt(sp.getApprovedAt())
                .createdAt(sp.getCreatedAt())
                .availableStock(availableStock)
                .build();
    }

    private SparePartsTransactionResponse toTransactionResponse(SparePartsTransaction tx) {
        ServicePart sp = tx.getServicePart();
        EquipmentServicePart esp = tx.getEquipmentServicePart();
        String serviceNumber = sp != null ? sp.getService().getServiceNumber()
                : esp != null ? esp.getService().getServiceNumber() : null;
        String equipmentName = esp != null ? esp.getService().getEquipment().getRegistrationNumber() : null;
        return SparePartsTransactionResponse.builder()
                .id(tx.getId())
                .sparePartId(tx.getSparePart().getId())
                .partName(tx.getSparePart().getName())
                .unit(tx.getSparePart().getUnit())
                .transactionType(tx.getTransactionType())
                .quantity(tx.getQuantity())
                .unitCost(tx.getUnitCost())
                .totalCost(tx.getTotalCost())
                .referenceType(tx.getReferenceType())
                .servicePartId(sp != null ? sp.getId() : null)
                .serviceNumber(serviceNumber)
                .vehicleRegistrationNumber(sp != null ? sp.getService().getVehicle().getRegistrationNumber()
                        : tx.getVehicle() != null ? tx.getVehicle().getRegistrationNumber() : null)
                .equipmentName(equipmentName)
                .requestedByName(tx.getConsumableIssueRequest() != null
                        ? tx.getConsumableIssueRequest().getRequestedBy().getName() : null)
                .supplierName(tx.getSupplierName())
                .invoiceNo(tx.getInvoiceNo())
                .invoiceDate(tx.getInvoiceDate())
                .notes(tx.getNotes())
                .createdById(tx.getCreatedBy().getId())
                .createdByName(tx.getCreatedBy().getName())
                .createdAt(tx.getCreatedAt())
                .build();
    }
}
