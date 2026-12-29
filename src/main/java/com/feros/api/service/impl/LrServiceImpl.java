package com.feros.api.service.impl;

import com.feros.api.util.TimeUtil;
import com.feros.api.dto.request.CreateLrRequest;
import com.feros.api.dto.request.LrChargeRequest;
import com.feros.api.dto.request.LrCheckpostRequest;
import com.feros.api.dto.request.UpdateLrRequest;
import com.feros.api.dto.response.LrChargeResponse;
import com.feros.api.dto.response.LrCheckpostResponse;
import com.feros.api.dto.response.LrResponse;
import com.feros.api.entity.*;
import com.feros.api.entity.master.ChargeType;
import com.feros.api.enums.LrStatus;
import com.feros.api.enums.OrderStatus;
import com.feros.api.enums.StaffAllocationStatus;
import com.feros.api.enums.VehicleAllocationStatus;
import com.feros.api.enums.VehicleStatusType;
import com.feros.api.exception.FerosException;
import com.feros.api.repository.*;
import com.feros.api.service.LrService;
import com.feros.api.service.NotificationService;
import com.feros.api.service.NumberGeneratorService;
import com.feros.api.enums.NotificationType;
import com.feros.api.enums.RoleName;
import com.feros.api.entity.VehicleMeterReading;
import com.feros.api.enums.MeterReadingType;
import com.feros.api.util.FreightUtil;
import com.feros.api.util.NumberUtil;
import com.feros.api.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.List;

@Service
@RequiredArgsConstructor
public class LrServiceImpl implements LrService {

    private final LrRepository lrRepository;
    private final LrCheckpostRepository lrCheckpostRepository;
    private final LrChargeRepository lrChargeRepository;
    private final TenantRepository tenantRepository;
    private final OrderRepository orderRepository;
    private final OrderVehicleAllocationRepository vehicleAllocationRepository;
    private final OrderStaffAllocationRepository staffAllocationRepository;
    private final VehicleStatusRepository vehicleStatusRepository;
    private final VehicleRepository vehicleRepository;
    private final ChargeTypeRepository chargeTypeRepository;
    private final UserRepository userRepository;
    private final VehicleMeterReadingRepository vehicleMeterReadingRepository;
    private final TenantSettingsRepository tenantSettingsRepository;
    private final AttendanceRepository attendanceRepository;
    private final NotificationService notificationService;
    private final InvoiceLrRepository invoiceLrRepository;
    private final NumberGeneratorService numberGenerator;

    private Long getCurrentTenantId() {
        return SecurityUtil.getCurrentTenantId();
    }

    private Tenant getCurrentTenant() {
        return tenantRepository.findByIdAndIsActiveTrue(getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Tenant not found", HttpStatus.NOT_FOUND));
    }

    private User getCurrentUser() {
        return userRepository.findById(SecurityUtil.getCurrentUserId())
                .orElseThrow(() -> new FerosException("User not found", HttpStatus.NOT_FOUND));
    }

    private void setVehicleStatus(com.feros.api.entity.Vehicle vehicle, VehicleStatusType type) {
        vehicleStatusRepository.findByStatusTypeAndIsActiveTrue(type)
                .ifPresent(status -> {
                    vehicle.setCurrentStatus(status);
                    vehicleRepository.save(vehicle);
                });
    }

    private String generateLrNumber(Tenant tenant) {
        return numberGenerator.generateFY(tenant.getId(), NumberUtil.Type.LR);
    }

    @Override
    @Transactional
    public LrResponse createLr(CreateLrRequest request) {
        Long tenantId = getCurrentTenantId();
        Tenant tenant = getCurrentTenant();

        if (lrRepository.existsByVehicleAllocationIdAndLrStatusNot(
                request.getVehicleAllocationId(), LrStatus.CANCELLED)) {
            throw new FerosException("LR already created for this vehicle allocation",
                    HttpStatus.CONFLICT);
        }

        OrderVehicleAllocation allocation = vehicleAllocationRepository
                .findByIdAndTenantIdAndIsActiveTrue(request.getVehicleAllocationId(), tenantId)
                .orElseThrow(() -> new FerosException("Vehicle allocation not found",
                        HttpStatus.NOT_FOUND));

        Order order = allocation.getOrder();
        Vehicle vehicle = allocation.getVehicle();

        if (vehicle.getCapacityInTons() == null) {
            throw new FerosException(
                "Vehicle " + vehicle.getRegistrationNumber() + " does not have a capacity set. Please update the vehicle details before creating an LR.",
                HttpStatus.BAD_REQUEST);
        }

        Lr lr = Lr.builder()
                .tenant(tenant)
                .lrNumber(generateLrNumber(tenant))
                .order(order)
                .vehicleAllocation(allocation)
                .lrDate(request.getLrDate() != null ? request.getLrDate() : TimeUtil.today())
                .vehicleCapacity(vehicle.getCapacityInTons())
                .allocatedWeight(allocation.getAllocatedWeight())
                .loadedWeight(request.getLoadedWeight())
                .loadedAt(request.getLoadedAt())
                .ewayBillNumber(request.getEwayBillNumber())
                .ewayBillDate(request.getEwayBillDate())
                .ewayBillValidUpto(request.getEwayBillValidUpto())
                .lrStatus(LrStatus.CREATED)
                .remarks(request.getRemarks())
                .driver(vehicle.getCurrentDriver())
                .cleaner(vehicle.getCurrentCleaner())
                .createdBy(getCurrentUser())
                .isActive(true)
                .build();

        // Update vehicle allocation status
        allocation.setAllocationStatus(VehicleAllocationStatus.LR_CREATED);
        vehicleAllocationRepository.save(allocation);

        Lr savedLr = lrRepository.save(lr);

        // Notify driver if already assigned — LR is ready, they can start the trip
        staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(allocation.getId())
                .stream()
                .filter(sa -> sa.getRole().getName() == RoleName.DRIVER
                        && sa.getAllocationStatus() == com.feros.api.enums.StaffAllocationStatus.ALLOCATED)
                .findFirst()
                .ifPresent(sa -> notificationService.sendToUser(savedLr.getTenant(), sa.getUser(),
                        NotificationType.TRIP_ASSIGNED,
                        "LR Ready — " + vehicle.getRegistrationNumber(),
                        "LR " + savedLr.getLrNumber() + " | Order " + order.getOrderNumber()
                                + " | Vehicle " + vehicle.getRegistrationNumber()
                                + " from " + order.getSourceCity().getName()
                                + " to " + order.getDestinationCity().getName()
                                + " — you can start the trip"));

        return mapToLrResponse(savedLr);
    }

    @Override
    public LrResponse getLrById(Long id) {
        return mapToLrResponse(lrRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("LR not found", HttpStatus.NOT_FOUND)));
    }

    @Override
    public List<LrResponse> getMyLrs() {
        Long tenantId = getCurrentTenantId();
        Long userId = SecurityUtil.getCurrentUserId();
        return lrRepository.findByTenantIdAndDriverUserId(tenantId, userId)
                .stream().map(this::mapToLrResponse).toList();
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public Page<LrResponse> getAllLrs(int page, int size, String search, LrStatus status, Long clientId) {
        Long tenantId = getCurrentTenantId();
        String role = SecurityUtil.getCurrentRole();
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").descending());
        if ("DRIVER".equals(role) || "CLEANER".equals(role)) {
            Long userId = SecurityUtil.getCurrentUserId();
            return lrRepository.findByTenantIdAndDriverUserIdPaged(tenantId, userId, pageable)
                    .map(this::mapToLrResponse);
        }
        String searchParam = (search != null && !search.isBlank()) ? search.trim() : null;
        return lrRepository.findAllPaged(tenantId, status, clientId, searchParam, pageable)
                .map(this::mapToLrResponse);
    }

    @Override
    public List<LrResponse> getLrsByOrder(Long orderId) {
        return lrRepository.findByOrderIdAndIsActiveTrue(orderId)
                .stream().map(this::mapToLrResponse).toList();
    }

    @Override
    @Transactional
    public LrResponse updateLr(Long id, UpdateLrRequest request) {
        Lr lr = lrRepository.findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("LR not found", HttpStatus.NOT_FOUND));

        boolean weightChanging = (request.getLoadedWeight() != null && !request.getLoadedWeight().equals(lr.getLoadedWeight()))
                || (request.getDeliveredWeight() != null && !request.getDeliveredWeight().equals(lr.getDeliveredWeight()));
        // Super admin / admin can override the invoice lock and edit anything (incl. delivered/invoiced LRs).
        if (weightChanging && invoiceLrRepository.existsByLrIdAndIsActiveTrue(lr.getId())
                && !SecurityUtil.isSuperAdminOrImpersonating() && !SecurityUtil.isAdmin()) {
            throw new FerosException(
                    "Weight cannot be changed — this LR is already invoiced. Cancel the invoice first, then edit the LR.",
                    HttpStatus.BAD_REQUEST);
        }

        // Super admin / admin may correct the LR document date
        if (request.getLrDate() != null
                && (SecurityUtil.isSuperAdminOrImpersonating() || SecurityUtil.isAdmin())) {
            lr.setLrDate(request.getLrDate());
        }
        if (request.getLoadedWeight() != null) lr.setLoadedWeight(request.getLoadedWeight());
        if (request.getLoadedAt() != null) lr.setLoadedAt(request.getLoadedAt());
        if (request.getEwayBillNumber() != null) lr.setEwayBillNumber(request.getEwayBillNumber());
        if (request.getEwayBillDate() != null) lr.setEwayBillDate(request.getEwayBillDate());
        if (request.getEwayBillValidUpto() != null) lr.setEwayBillValidUpto(request.getEwayBillValidUpto());
        if (request.getDeliveredWeight() != null) {
            lr.setDeliveredWeight(request.getDeliveredWeight());
        }
        if (request.getDeliveredAt() != null) lr.setDeliveredAt(request.getDeliveredAt());
        if (request.getRemarks() != null) lr.setRemarks(request.getRemarks());

        if (request.getLrStatus() != null) {
            LrStatus current = lr.getLrStatus();
            LrStatus next = request.getLrStatus();

            if (!SecurityUtil.isSuperAdminOrImpersonating() && !SecurityUtil.isAdmin()) {
                // Terminal states — no changes allowed once reached
                if (current == LrStatus.DELIVERED) {
                    throw new FerosException("LR is already delivered and cannot be modified", HttpStatus.BAD_REQUEST);
                }
                if (current == LrStatus.CANCELLED) {
                    throw new FerosException("LR is already cancelled and cannot be modified", HttpStatus.BAD_REQUEST);
                }

                // Enforce forward-only transitions
                boolean validTransition = switch (current) {
                    case CREATED       -> next == LrStatus.WEIGHT_LOADED || next == LrStatus.IN_TRANSIT || next == LrStatus.CANCELLED;
                    case WEIGHT_LOADED -> next == LrStatus.IN_TRANSIT    || next == LrStatus.CANCELLED;
                    case IN_TRANSIT    -> next == LrStatus.DELIVERED      || next == LrStatus.CANCELLED;
                    default            -> false;
                };
                if (!validTransition) {
                    throw new FerosException(
                        "Invalid status transition: " + current + " → " + next,
                        HttpStatus.BAD_REQUEST);
                }
            }

            lr.setLrStatus(next);

            // Sync vehicle allocation status
            OrderVehicleAllocation allocation = lr.getVehicleAllocation();
            Order order = lr.getOrder();

            if (request.getLrStatus() == LrStatus.WEIGHT_LOADED) {
                // Weight recorded by supervisor — no order/vehicle/staff status change yet.
                // Driver will explicitly start the trip from mobile (→ IN_TRANSIT).

            } else if (request.getLrStatus() == LrStatus.IN_TRANSIT) {
                // Attendance gate check
                tenantSettingsRepository.findByTenantId(getCurrentTenantId()).ifPresent(settings -> {
                    if (Boolean.TRUE.equals(settings.getAttendanceEnforced())) {
                        Long userId = SecurityUtil.getCurrentUserId();
                        LocalDate today = TimeUtil.today();
                        boolean marked = attendanceRepository
                                .existsByUserIdAndTenantIdAndAttendanceDateAndIsActiveTrue(
                                        userId, getCurrentTenantId(), today);
                        if (!marked) {
                            throw new FerosException(
                                    "Attendance not marked for today. Please mark attendance before starting the trip.",
                                    HttpStatus.FORBIDDEN);
                        }
                    }
                });

                // ODM validation — start odometer required
                if (request.getStartOdometer() == null) {
                    throw new FerosException("Start odometer reading is required to start the trip",
                            HttpStatus.BAD_REQUEST);
                }
                com.feros.api.entity.Vehicle odmVehicle = allocation.getVehicle();
                if (odmVehicle.getCurrentOdometerReading() != null &&
                    request.getStartOdometer().compareTo(odmVehicle.getCurrentOdometerReading()) < 0) {
                    throw new FerosException(
                        "Start odometer (" + request.getStartOdometer() + " km) cannot be less than last recorded reading (" + odmVehicle.getCurrentOdometerReading() + " km)",
                        HttpStatus.BAD_REQUEST);
                }
                VehicleMeterReading startReading = VehicleMeterReading.builder()
                        .tenant(lr.getTenant())
                        .vehicle(odmVehicle)
                        .readingKm(request.getStartOdometer())
                        .readingType(MeterReadingType.TRIP_START)
                        .lr(lr)
                        .photoUrl(request.getStartOdometerPhotoUrl())
                        .recordedBy(getCurrentUser())
                        .recordedAt(TimeUtil.nowIst())
                        .isActive(true)
                        .build();
                vehicleMeterReadingRepository.save(startReading);
                odmVehicle.setCurrentOdometerReading(request.getStartOdometer());
                vehicleRepository.save(odmVehicle);

                lr.setStartedBy(getCurrentUser());
                allocation.setAllocationStatus(VehicleAllocationStatus.IN_TRANSIT);
                order.setOrderStatus(OrderStatus.IN_TRANSIT);
                orderRepository.save(order);
                setVehicleStatus(allocation.getVehicle(), VehicleStatusType.ON_TRIP);

                List<OrderStaffAllocation> staffAllocations =
                        staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(allocation.getId());
                for (OrderStaffAllocation sa : staffAllocations) {
                    if (sa.getAllocationStatus() == StaffAllocationStatus.ALLOCATED) {
                        sa.setAllocationStatus(StaffAllocationStatus.IN_TRANSIT);
                        sa.setActualStartDate(TimeUtil.today());
                    }
                }
                staffAllocationRepository.saveAll(staffAllocations);

                String tripStartVehicleReg = allocation.getVehicle().getRegistrationNumber();
                String tripStartDest = order.getDestinationCity().getName();
                String tripStartDriverName = lr.getStartedBy() != null ? lr.getStartedBy().getName() : "Driver";
                String tripStartTime = TimeUtil.nowIst().format(java.time.format.DateTimeFormatter.ofPattern("dd MMM hh:mm a"));
                String tripStartOdometer = request.getStartOdometer() != null ? request.getStartOdometer().toPlainString() : "-";
                for (OrderStaffAllocation sa : staffAllocations) {
                    if (sa.getAllocationStatus() == StaffAllocationStatus.IN_TRANSIT) {
                        notificationService.sendToUser(lr.getTenant(), sa.getUser(), NotificationType.TRIP_STARTED,
                                "Trip Started",
                                "Your trip to " + tripStartDest + " has started. Vehicle: " + tripStartVehicleReg + " (LR: " + lr.getLrNumber() + ")");
                    }
                }
                notificationService.sendToRoles(lr.getTenant(),
                        List.of(RoleName.SUPERVISOR, RoleName.OFFICE_STAFF, RoleName.ADMIN),
                        NotificationType.TRIP_STARTED,
                        "Trip Started — " + tripStartVehicleReg,
                        tripStartVehicleReg + " | Order " + order.getOrderNumber() + " | LR " + lr.getLrNumber()
                                + " trip started by " + tripStartDriverName
                                + " at " + tripStartTime
                                + " | Odometer: " + tripStartOdometer + " km",
                        Map.of("type", "NEW_ORDER", "orderId", String.valueOf(order.getId())));

            } else if (request.getLrStatus() == LrStatus.CANCELLED) {
                // Revert allocation back to ALLOCATED — vehicle is still assigned to order, just no LR
                allocation.setAllocationStatus(VehicleAllocationStatus.ALLOCATED);
                // Vehicle goes back to ASSIGNED (still allocated to order)
                setVehicleStatus(allocation.getVehicle(), VehicleStatusType.ASSIGNED);

                // Revert staff on this vehicle allocation back to ALLOCATED
                List<OrderStaffAllocation> staffAllocations =
                        staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(allocation.getId());
                List<OrderStaffAllocation> wasInTransit = new java.util.ArrayList<>();
                for (OrderStaffAllocation sa : staffAllocations) {
                    if (sa.getAllocationStatus() == StaffAllocationStatus.IN_TRANSIT) {
                        wasInTransit.add(sa);
                        sa.setAllocationStatus(StaffAllocationStatus.ALLOCATED);
                        sa.setActualStartDate(null);
                    }
                }
                staffAllocationRepository.saveAll(staffAllocations);
                String cancelledDest = order.getDestinationCity().getName();
                for (OrderStaffAllocation sa : wasInTransit) {
                    notificationService.sendToUser(lr.getTenant(), sa.getUser(), NotificationType.TRIP_CANCELLED,
                            "Trip Cancelled",
                            "LR " + lr.getLrNumber() + " to " + cancelledDest + " has been cancelled. Your trip has been cancelled.");
                }
                notificationService.sendToRoles(lr.getTenant(), List.of(RoleName.OFFICE_STAFF, RoleName.ADMIN),
                        NotificationType.TRIP_CANCELLED,
                        "LR Cancelled",
                        "LR " + lr.getLrNumber() + " to " + cancelledDest + " has been cancelled.");

            } else if (request.getLrStatus() == LrStatus.DELIVERED) {
                // ODM validation — end odometer required
                if (request.getEndOdometer() == null) {
                    throw new FerosException("End odometer reading is required to complete the trip",
                            HttpStatus.BAD_REQUEST);
                }
                java.util.Optional<VehicleMeterReading> startReadingOpt =
                        vehicleMeterReadingRepository
                                .findTopByLrIdAndReadingTypeAndIsActiveTrueOrderByRecordedAtAsc(
                                        lr.getId(), MeterReadingType.TRIP_START);
                java.math.BigDecimal startKm = startReadingOpt
                        .map(VehicleMeterReading::getReadingKm)
                        .orElse(java.math.BigDecimal.ZERO);
                if (request.getEndOdometer().compareTo(startKm) <= 0) {
                    throw new FerosException(
                        "End odometer (" + request.getEndOdometer() + " km) must be greater than start odometer (" + startKm + " km)",
                        HttpStatus.BAD_REQUEST);
                }
                com.feros.api.entity.Vehicle endVehicle = allocation.getVehicle();
                VehicleMeterReading endReading = VehicleMeterReading.builder()
                        .tenant(lr.getTenant())
                        .vehicle(endVehicle)
                        .readingKm(request.getEndOdometer())
                        .readingType(MeterReadingType.TRIP_END)
                        .lr(lr)
                        .photoUrl(request.getEndOdometerPhotoUrl())
                        .recordedBy(getCurrentUser())
                        .recordedAt(TimeUtil.nowIst())
                        .isActive(true)
                        .build();
                vehicleMeterReadingRepository.save(endReading);
                endVehicle.setCurrentOdometerReading(request.getEndOdometer());
                vehicleRepository.save(endVehicle);

                lr.setCompletedBy(getCurrentUser());
                allocation.setAllocationStatus(VehicleAllocationStatus.DELIVERED);

                // Note: order.totalWeightFulfilled tracks assigned weight (set at allocation time).
                // Do NOT add deliveredWeight here — that would double-count.

                // Recalculate order status based on all vehicle allocations for this order.
                // Current allocation is already set to DELIVERED in memory — check all others in DB.
                List<OrderVehicleAllocation> allAllocations =
                        vehicleAllocationRepository.findByOrderIdAndIsActiveTrue(order.getId());

                // All non-cancelled allocations delivered?
                boolean allAllocationsDelivered = allAllocations.stream()
                        .filter(va -> va.getAllocationStatus() != VehicleAllocationStatus.CANCELLED)
                        .allMatch(va ->
                                va.getId().equals(allocation.getId())
                                || va.getAllocationStatus() == VehicleAllocationStatus.DELIVERED);

                // Total weight assigned across all non-cancelled allocations
                java.math.BigDecimal totalAllocated = allAllocations.stream()
                        .filter(va -> va.getAllocationStatus() != VehicleAllocationStatus.CANCELLED)
                        .map(OrderVehicleAllocation::getAllocatedWeight)
                        .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);

                boolean allWeightAllocated = totalAllocated.compareTo(order.getTotalWeight()) >= 0;

                // Always complete staff for this vehicle allocation — their trip is done
                List<OrderStaffAllocation> staffAllocations =
                        staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(allocation.getId());
                for (OrderStaffAllocation sa : staffAllocations) {
                    sa.setAllocationStatus(StaffAllocationStatus.COMPLETED);
                    sa.setActualEndDate(TimeUtil.today());
                }
                staffAllocationRepository.saveAll(staffAllocations);

                String tripEndVehicleReg = allocation.getVehicle().getRegistrationNumber();
                String tripEndDest = order.getDestinationCity().getName();
                String tripEndDriverName = lr.getCompletedBy() != null ? lr.getCompletedBy().getName() : "Driver";
                String tripEndTime = TimeUtil.nowIst().format(java.time.format.DateTimeFormatter.ofPattern("dd MMM hh:mm a"));
                String tripEndOdometer = request.getEndOdometer() != null ? request.getEndOdometer().toPlainString() : "-";
                for (OrderStaffAllocation sa : staffAllocations) {
                    notificationService.sendToUser(lr.getTenant(), sa.getUser(), NotificationType.TRIP_COMPLETED,
                            "Trip Completed",
                            "Your trip to " + tripEndDest + " is complete. Vehicle: " + tripEndVehicleReg + " (LR: " + lr.getLrNumber() + ")");
                }
                notificationService.sendToRoles(lr.getTenant(),
                        List.of(RoleName.SUPERVISOR, RoleName.OFFICE_STAFF, RoleName.ADMIN),
                        NotificationType.TRIP_COMPLETED,
                        "Trip Ended — " + tripEndVehicleReg,
                        tripEndVehicleReg + " | Order " + order.getOrderNumber() + " | LR " + lr.getLrNumber()
                                + " trip ended by " + tripEndDriverName
                                + " at " + tripEndTime
                                + " | Odometer: " + tripEndOdometer + " km",
                        Map.of("type", "NEW_ORDER", "orderId", String.valueOf(order.getId())));

                // Set actual delivery date and free the vehicle regardless
                allocation.setActualDeliveryDate(TimeUtil.today());
                setVehicleStatus(allocation.getVehicle(), VehicleStatusType.AVAILABLE);

                if (allAllocationsDelivered && allWeightAllocated) {
                    order.setOrderStatus(OrderStatus.DELIVERED);
                    orderRepository.save(order);
                    notificationService.sendToRoles(lr.getTenant(),
                            List.of(RoleName.OFFICE_STAFF, RoleName.ADMIN),
                            NotificationType.TRIP_COMPLETED,
                            "Order Fully Delivered — Ready to Invoice",
                            "Order " + order.getOrderNumber() + " | " + order.getClient().getClientName()
                                    + " | All vehicles delivered. Generate invoice now.",
                            Map.of("type", "ORDER_DELIVERED", "orderId", String.valueOf(order.getId())));
                } else {
                    order.setOrderStatus(OrderStatus.PARTIALLY_DELIVERED);
                    orderRepository.save(order);
                }
            }

            vehicleAllocationRepository.save(allocation);
        }

        lrRepository.save(lr);
        // Re-fetch to pick up DB-generated columns (weight_variance, is_overloaded, overload_weight)
        return mapToLrResponse(lrRepository.findById(lr.getId()).orElse(lr));
    }

    @Override
    @Transactional
    public LrCheckpostResponse addCheckpost(Long lrId, LrCheckpostRequest request) {
        Long tenantId = getCurrentTenantId();
        Lr lr = lrRepository.findByIdAndTenantIdAndIsActiveTrue(lrId, tenantId)
                .orElseThrow(() -> new FerosException("LR not found", HttpStatus.NOT_FOUND));

        LrCheckpost checkpost = LrCheckpost.builder()
                .tenant(getCurrentTenant())
                .lr(lr)
                .checkpostName(request.getCheckpostName())
                .location(request.getLocation())
                .fineAmount(request.getFineAmount())
                .fineReceiptNumber(request.getFineReceiptNumber())
                .finePaidAt(request.getFinePaidAt())
                .remarks(request.getRemarks())
                .isActive(true)
                .build();

        return mapToCheckpostResponse(lrCheckpostRepository.save(checkpost));
    }

    @Override
    public List<LrCheckpostResponse> getCheckposts(Long lrId) {
        return lrCheckpostRepository.findByLrIdAndIsActiveTrue(lrId)
                .stream().map(this::mapToCheckpostResponse).toList();
    }

    @Override
    @Transactional
    public LrChargeResponse addCharge(Long lrId, LrChargeRequest request) {
        Long tenantId = getCurrentTenantId();
        Lr lr = lrRepository.findByIdAndTenantIdAndIsActiveTrue(lrId, tenantId)
                .orElseThrow(() -> new FerosException("LR not found", HttpStatus.NOT_FOUND));

        ChargeType chargeType = chargeTypeRepository
                .findByIdAndTenantId(request.getChargeTypeId(), tenantId)
                .orElseThrow(() -> new FerosException("Charge type not found", HttpStatus.NOT_FOUND));

        LrCharge charge = LrCharge.builder()
                .tenant(getCurrentTenant())
                .lr(lr)
                .chargeType(chargeType)
                .amount(request.getAmount())
                .remarks(request.getRemarks())
                .isActive(true)
                .build();

        return mapToChargeResponse(lrChargeRepository.save(charge));
    }

    @Override
    public List<LrChargeResponse> getCharges(Long lrId) {
        return lrChargeRepository.findByLrIdAndIsActiveTrue(lrId)
                .stream().map(this::mapToChargeResponse).toList();
    }

    @Override
    @Transactional
    public void deleteLr(Long id) {
        Lr lr = lrRepository.findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("LR not found", HttpStatus.NOT_FOUND));

        if (invoiceLrRepository.existsByLrIdAndIsActiveTrue(lr.getId())) {
            throw new FerosException("LR " + lr.getLrNumber() + " is already invoiced and cannot be deleted", HttpStatus.BAD_REQUEST);
        }

        // Soft-delete staff allocations + vehicle allocation tied to this LR
        OrderVehicleAllocation allocation = lr.getVehicleAllocation();
        if (allocation != null) {
            staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(allocation.getId())
                    .forEach(sa -> { sa.setIsActive(false); staffAllocationRepository.save(sa); });
            allocation.setIsActive(false);
            vehicleAllocationRepository.save(allocation);
        }

        lr.setIsActive(false);
        lrRepository.save(lr);

        // Recalculate order fulfilled weight from remaining active LRs
        Order order = lr.getOrder();
        if (order != null) {
            BigDecimal totalFulfilled = lrRepository.findByOrderIdAndIsActiveTrue(order.getId()).stream()
                    .map(Lr::getAllocatedWeight)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            order.setTotalWeightFulfilled(totalFulfilled);
            orderRepository.save(order);
        }
    }

    @Override
    @Transactional
    public void deleteCheckpost(Long checkpostId) {
        LrCheckpost checkpost = lrCheckpostRepository.findById(checkpostId)
                .orElseThrow(() -> new FerosException("Checkpost not found", HttpStatus.NOT_FOUND));
        checkpost.setIsActive(false);
        lrCheckpostRepository.save(checkpost);
    }

    @Override
    @Transactional
    public void deleteCharge(Long chargeId) {
        LrCharge charge = lrChargeRepository.findById(chargeId)
                .orElseThrow(() -> new FerosException("Charge not found", HttpStatus.NOT_FOUND));
        charge.setIsActive(false);
        lrChargeRepository.save(charge);
    }

    @Override
    public Page<LrResponse> getLrsByVehicle(Long vehicleId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return lrRepository.findByVehicleIdPaged(vehicleId, pageable).map(this::mapToLrResponse);
    }

    // ===================== MAPPERS =====================
    private LrResponse mapToLrResponse(Lr lr) {
        var allocation = lr.getVehicleAllocation();
        Vehicle vehicle = allocation != null ? allocation.getVehicle() : null;
        Long invoiceId     = invoiceLrRepository.findInvoiceIdsByLrId(lr.getId()).stream().findFirst().orElse(null);
        String invoiceNumber = invoiceLrRepository.findInvoiceNumbersByLrId(lr.getId()).stream().findFirst().orElse(null);
        // Overload (loaded vs vehicle capacity) is a tons-only concept — suppress it when the
        // order is measured in a non-weight unit (bags, litres…), where it's unknowable.
        boolean unitIsTons = lr.getOrder().getUnit() == null
                || "Tons".equalsIgnoreCase(lr.getOrder().getUnit().getName());

        // Billable amounts (same basis as invoice creation) for the creation preview.
        var checkpostList = lrCheckpostRepository.findByLrIdAndIsActiveTrue(lr.getId());
        var chargeList    = lrChargeRepository.findByLrIdAndIsActiveTrue(lr.getId());
        BigDecimal freightAmt = FreightUtil.calculateFreight(lr, lr.getOrder());
        BigDecimal chargesAmt = chargeList.stream()
                .map(c -> c.getAmount() != null ? c.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal checkpostFineAmt = checkpostList.stream()
                .map(c -> c.getFineAmount() != null ? c.getFineAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal billableAmt = freightAmt.add(chargesAmt).add(checkpostFineAmt);

        return LrResponse.builder()
                .id(lr.getId())
                .tenantId(lr.getTenant().getId())
                .lrNumber(lr.getLrNumber())
                .paperLrNumber(lr.getPaperLrNumber())
                .orderId(lr.getOrder().getId())
                .orderNumber(lr.getOrder().getOrderNumber())
                .vehicleAllocationId(allocation != null ? allocation.getId() : null)
                .vehicleId(vehicle != null ? vehicle.getId() : null)
                .vehicleRegistrationNumber(vehicle != null ? vehicle.getRegistrationNumber() : null)
                .vehicleTypeName(vehicle != null && vehicle.getVehicleType() != null ?
                        vehicle.getVehicleType().getName() : null)
                .clientId(lr.getOrder().getClient().getId())
                .clientName(lr.getOrder().getClient().getClientName())
                .billingClientId(lr.getOrder().getEffectiveBillingClient().getId())
                .billingClientName(lr.getOrder().getEffectiveBillingClient().getClientName())
                .unitName(lr.getOrder().getUnitLabel())
                .materialTypeName(lr.getOrder().getMaterialType() != null ?
                        lr.getOrder().getMaterialType().getName() : null)
                .fromCity(lr.getOrder().getSourceCity() != null ? lr.getOrder().getSourceCity().getName() : null)
                .fromState(lr.getOrder().getSourceState() != null ? lr.getOrder().getSourceState().getName() : null)
                .toCity(lr.getOrder().getDestinationCity() != null ? lr.getOrder().getDestinationCity().getName() : null)
                .toState(lr.getOrder().getDestinationState() != null ? lr.getOrder().getDestinationState().getName() : null)
                .lrDate(lr.getLrDate())
                .vehicleCapacity(lr.getVehicleCapacity())
                .allocatedWeight(lr.getAllocatedWeight())
                .loadedWeight(lr.getLoadedWeight())
                .overloadWeight(unitIsTons ? lr.getOverloadWeight() : null)
                .deliveredWeight(lr.getDeliveredWeight())
                .weightVariance(lr.getWeightVariance())
                .isOverloaded(unitIsTons ? lr.getIsOverloaded() : Boolean.FALSE)
                .loadedAt(lr.getLoadedAt())
                .deliveredAt(lr.getDeliveredAt())
                .currentVehicleOdometer(vehicle != null
                        ? vehicleMeterReadingRepository.findLatestTripEndByVehicle(vehicle.getId())
                                .stream().findFirst().map(VehicleMeterReading::getReadingKm).orElse(vehicle.getCurrentOdometerReading())
                        : null)
                .startOdometer(vehicleMeterReadingRepository
                        .findTopByLrIdAndReadingTypeAndIsActiveTrueOrderByRecordedAtAsc(
                                lr.getId(), MeterReadingType.TRIP_START)
                        .map(VehicleMeterReading::getReadingKm).orElse(null))
                .startOdometerRecordedAt(vehicleMeterReadingRepository
                        .findTopByLrIdAndReadingTypeAndIsActiveTrueOrderByRecordedAtAsc(
                                lr.getId(), MeterReadingType.TRIP_START)
                        .map(VehicleMeterReading::getRecordedAt).orElse(null))
                .endOdometer(vehicleMeterReadingRepository
                        .findTopByLrIdAndReadingTypeAndIsActiveTrueOrderByRecordedAtAsc(
                                lr.getId(), MeterReadingType.TRIP_END)
                        .map(VehicleMeterReading::getReadingKm).orElse(null))
                .endOdometerRecordedAt(vehicleMeterReadingRepository
                        .findTopByLrIdAndReadingTypeAndIsActiveTrueOrderByRecordedAtAsc(
                                lr.getId(), MeterReadingType.TRIP_END)
                        .map(VehicleMeterReading::getRecordedAt).orElse(null))
                .ewayBillNumber(lr.getEwayBillNumber())
                .ewayBillDate(lr.getEwayBillDate())
                .ewayBillValidUpto(lr.getEwayBillValidUpto())
                .lrStatus(lr.getLrStatus())
                .remarks(lr.getRemarks())
                .invoiceId(invoiceId)
                .invoiceNumber(invoiceNumber)
                .freightAmount(freightAmt)
                .chargesAmount(chargesAmt)
                .checkpostFineAmount(checkpostFineAmt)
                .billableAmount(billableAmt)
                .checkposts(checkpostList.stream().map(this::mapToCheckpostResponse).toList())
                .charges(chargeList.stream().map(this::mapToChargeResponse).toList())
                .createdById(lr.getCreatedBy().getId())
                .createdByName(lr.getCreatedBy().getName())
                .driverId(lr.getDriver() != null ? lr.getDriver().getId() : null)
                .driverName(lr.getDriver() != null ? lr.getDriver().getName() : null)
                .driverPhone(lr.getDriver() != null ? lr.getDriver().getPhone() : null)
                .cleanerId(lr.getCleaner() != null ? lr.getCleaner().getId() : null)
                .cleanerName(lr.getCleaner() != null ? lr.getCleaner().getName() : null)
                .cleanerPhone(lr.getCleaner() != null ? lr.getCleaner().getPhone() : null)
                .startedByName(lr.getStartedBy() != null ? lr.getStartedBy().getName() : null)
                .startedByRole(lr.getStartedBy() != null ? firstRole(lr.getStartedBy()) : null)
                .completedByName(lr.getCompletedBy() != null ? lr.getCompletedBy().getName() : null)
                .completedByRole(lr.getCompletedBy() != null ? firstRole(lr.getCompletedBy()) : null)
                .isActive(lr.getIsActive())
                .createdAt(lr.getCreatedAt())
                .updatedAt(lr.getUpdatedAt())
                .build();
    }


    private String firstRole(com.feros.api.entity.User user) {
        return user.getRoles().stream()
                .findFirst()
                .map(r -> r.getName().name())
                .orElse(null);
    }

    private LrCheckpostResponse mapToCheckpostResponse(LrCheckpost c) {
        return LrCheckpostResponse.builder()
                .id(c.getId())
                .checkpostName(c.getCheckpostName())
                .location(c.getLocation())
                .fineAmount(c.getFineAmount())
                .fineReceiptNumber(c.getFineReceiptNumber())
                .finePaidAt(c.getFinePaidAt())
                .remarks(c.getRemarks())
                .createdAt(c.getCreatedAt())
                .build();
    }

    private LrChargeResponse mapToChargeResponse(LrCharge c) {
        return LrChargeResponse.builder()
                .id(c.getId())
                .chargeTypeId(c.getChargeType().getId())
                .chargeTypeName(c.getChargeType().getName())
                .amount(c.getAmount())
                .remarks(c.getRemarks())
                .createdAt(c.getCreatedAt())
                .build();
    }
}