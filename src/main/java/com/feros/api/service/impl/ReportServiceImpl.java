package com.feros.api.service.impl;

import com.feros.api.dto.response.report.*;
import com.feros.api.entity.*;
import com.feros.api.enums.AttendanceApprovalStatus;
import com.feros.api.enums.LrStatus;
import com.feros.api.enums.MeterReadingType;
import com.feros.api.enums.OrderStatus;
import com.feros.api.enums.PayrollStatus;
import com.feros.api.enums.ServiceStatus;
import com.feros.api.enums.ServiceTriggeredBy;
import com.feros.api.enums.OrderPaymentStatus;
import com.feros.api.enums.InvoiceStatus;
import com.feros.api.enums.StockTransactionType;
import com.feros.api.enums.TyreStatus;
import com.feros.api.enums.TripScope;
import com.feros.api.entity.Client;
import com.feros.api.entity.Vehicle;
import com.feros.api.repository.*;
import com.feros.api.service.ReportService;
import com.feros.api.service.StaffVehicleDayResolver;
import com.feros.api.exception.FerosException;
import com.feros.api.enums.BillingOn;
import com.feros.api.util.FreightUtil;
import com.feros.api.util.SecurityUtil;
import com.feros.api.util.TimeUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReportServiceImpl implements ReportService {

    // Vehicle reports are grouped by body type (Tipper, DCM…), then by wheeler/tyre count, then reg no.
    private static final Comparator<Vehicle> BY_VEHICLE_TYPE = Comparator
            .comparing((Vehicle v) -> v.getVehicleBodyType() != null ? v.getVehicleBodyType().getName() : null,
                    Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
            .thenComparing(v -> v.getVehicleType() != null ? v.getVehicleType().getTyreCount() : null,
                    Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(v -> v.getRegistrationNumber() != null ? v.getRegistrationNumber() : "",
                    String.CASE_INSENSITIVE_ORDER);

    private final com.feros.api.service.LeaseShiftPayResolver leaseShiftPayResolver;
    private final StaffVehicleDayResolver staffVehicleDayResolver;
    private final com.feros.api.repository.LeaseShiftAssignmentRepository leaseShiftAssignmentRepository;
    private final VehicleRepository vehicleRepository;
    private final VehicleFuelLogRepository fuelLogRepository;
    private final VehicleMeterReadingRepository meterReadingRepository;
    private final VehicleBreakdownRepository breakdownRepository;
    private final VehicleDocumentRepository documentRepository;
    private final VehicleServiceRepository vehicleServiceRepository;
    private final AttendanceRepository attendanceRepository;
    private final LrRepository lrRepository;
    private final OrderRepository orderRepository;
    private final com.feros.api.repository.OrderPaymentRepository orderPaymentRepository;
    private final InvoiceRepository invoiceRepository;
    private final InvoicePaymentRepository invoicePaymentRepository;
    private final InvoiceCreditNoteRepository invoiceCreditNoteRepository;
    private final LrTripExpenseRepository tripExpenseRepository;
    private final LrTripExpenseItemRepository tripExpenseItemRepository;
    private final InvoiceLrRepository invoiceLrRepository;
    private final SparePartsInventoryRepository sparePartsInventoryRepository;
    private final SparePartsTransactionRepository sparePartsTransactionRepository;
    private final ServicePartRepository servicePartRepository;
    private final TyreRepository tyreRepository;
    private final VehicleTyreFittingRepository vehicleTyreFittingRepository;
    private final TyreRequestRepository tyreRequestRepository;
    private final TyreRotationLogRepository tyreRotationLogRepository;
    private final TyreRotationItemRepository tyreRotationItemRepository;
    private final PayrollRepository payrollRepository;
    private final PayrollDeductionRepository payrollDeductionRepository;
    private final SalaryAdvanceRepository salaryAdvanceRepository;
    private final StaffProfileRepository staffProfileRepository;
    private final VehicleStaffAssignmentRepository vehicleStaffAssignmentRepository;
    private final OrderStaffAllocationRepository orderStaffAllocationRepository;
    private final OrderVehicleAllocationRepository orderVehicleAllocationRepository;
    private final VehicleServiceTaskRepository vehicleServiceTaskRepository;
    private final LeaseDriverAssignmentLogRepository leaseDriverAssignmentLogRepository;
    private final com.feros.api.repository.LeaseCleanerAssignmentLogRepository leaseCleanerAssignmentLogRepository;
    private final UserRepository userRepository;
    private final com.feros.api.repository.MachineShiftAssignmentRepository machineShiftAssignmentRepository;
    private final com.feros.api.repository.MachineOperatorAssignmentLogRepository machineOperatorLogRepository;
    private final com.feros.api.repository.MachineCleanerAssignmentLogRepository machineCleanerLogRepository;
    private final com.feros.api.repository.EquipmentRepository equipmentRepository;
    private final com.feros.api.repository.EquipmentBreakdownRepository equipmentBreakdownRepository;
    private final com.feros.api.repository.EquipmentServiceRepository equipmentServiceRepository;
    private final com.feros.api.repository.EquipmentFuelLogRepository equipmentFuelLogRepository;
    private final com.feros.api.repository.EquipmentMeterReadingRepository equipmentMeterReadingRepository;
    private final com.feros.api.repository.EquipmentDocumentRepository equipmentDocumentRepository;
    private final com.feros.api.repository.MachineAssignmentRepository machineAssignmentRepository;
    private final com.feros.api.repository.WorkOrderRepository workOrderRepository;
    private final com.feros.api.repository.EquipmentDailyLogRepository equipmentDailyLogRepository;
    private final com.feros.api.repository.EquipmentInvoiceRepository equipmentInvoiceRepository;
    private final com.feros.api.service.EquipmentReceivablesService equipmentReceivablesService;

    // ── Equipment crew parity reports ───────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<OperatorAssignmentRow> getOperatorAssignments(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        java.time.LocalDateTime from = startDate.atStartOfDay();
        java.time.LocalDateTime to = endDate.atTime(23, 59, 59);
        List<OperatorAssignmentRow> rows = new java.util.ArrayList<>();

        // Shift crew — one row per operator/cleaner per shift per day
        for (com.feros.api.entity.MachineShiftAssignment a : machineShiftAssignmentRepository
                .findOverlappingByTenantId(tenantId, startDate, endDate)) {
            com.feros.api.entity.Equipment eq = a.getMachineAssignment().getEquipment();
            com.feros.api.entity.WorkOrder wo = a.getMachineAssignment().getWorkOrder();
            String shiftLabel = "Shift " + a.getWorkOrderShift().getShiftNumber() + " · "
                    + a.getWorkOrderShift().getStartTime() + "–" + a.getWorkOrderShift().getEndTime();
            if (a.getOperatorStaff() != null)
                rows.add(crewRow(a.getOperatorStaff().getUser().getName(), "Operator", eq, wo,
                        shiftLabel, a.getWorkDate(), a.getWorkDate(), a.getOperatorPaySnapshot()));
            if (a.getCleanerStaff() != null)
                rows.add(crewRow(a.getCleanerStaff().getUser().getName(), "Cleaner", eq, wo,
                        shiftLabel, a.getWorkDate(), a.getWorkDate(), a.getCleanerPaySnapshot()));
        }
        // Standing operators
        for (com.feros.api.entity.MachineOperatorAssignmentLog l : machineOperatorLogRepository
                .findOverlappingByTenantId(tenantId, from, to)) {
            rows.add(crewRow(l.getOperatorStaff().getUser().getName(), "Operator",
                    l.getMachineAssignment().getEquipment(), l.getMachineAssignment().getWorkOrder(),
                    "Standing", l.getAssignedAt().toLocalDate(),
                    l.getUnassignedAt() != null ? l.getUnassignedAt().toLocalDate() : null, null));
        }
        // Standing cleaners
        for (com.feros.api.entity.MachineCleanerAssignmentLog l : machineCleanerLogRepository
                .findOverlappingByTenantId(tenantId, from, to)) {
            rows.add(crewRow(l.getCleanerStaff().getUser().getName(), "Cleaner",
                    l.getMachineAssignment().getEquipment(), l.getMachineAssignment().getWorkOrder(),
                    "Standing", l.getAssignedAt().toLocalDate(),
                    l.getUnassignedAt() != null ? l.getUnassignedAt().toLocalDate() : null, null));
        }
        rows.sort(java.util.Comparator.comparing(OperatorAssignmentRow::getFromDate,
                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        return rows;
    }

    private static OperatorAssignmentRow crewRow(String staff, String role,
            com.feros.api.entity.Equipment eq, com.feros.api.entity.WorkOrder wo, String type,
            LocalDate fromD, LocalDate toD, java.math.BigDecimal pay) {
        return OperatorAssignmentRow.builder()
                .staffName(staff).role(role)
                .machine(eq.getRegistrationNumber() != null ? eq.getRegistrationNumber() : eq.getSerialNumber())
                .equipmentType(eq.getEquipmentType() != null ? eq.getEquipmentType().getName() : null)
                .workOrderNumber(wo.getWoNumber())
                .clientName(wo.getClient() != null ? wo.getClient().getClientName() : null)
                .assignmentType(type).fromDate(fromD).toDate(toD).pay(pay)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MachineStaffCostRow> getMachineStaffCost(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        // machineAssignmentId → accumulator
        Map<Long, java.math.BigDecimal[]> opCl = new java.util.LinkedHashMap<>();
        Map<Long, com.feros.api.entity.MachineAssignment> machines = new java.util.HashMap<>();
        for (com.feros.api.entity.MachineShiftAssignment a : machineShiftAssignmentRepository
                .findOverlappingByTenantId(tenantId, startDate, endDate)) {
            Long key = a.getMachineAssignment().getId();
            machines.putIfAbsent(key, a.getMachineAssignment());
            java.math.BigDecimal[] acc = opCl.computeIfAbsent(key,
                    k -> new java.math.BigDecimal[]{java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO});
            if (a.getOperatorStaff() != null && a.getOperatorPaySnapshot() != null)
                acc[0] = acc[0].add(a.getOperatorPaySnapshot());
            if (a.getCleanerStaff() != null && a.getCleanerPaySnapshot() != null)
                acc[1] = acc[1].add(a.getCleanerPaySnapshot());
        }
        List<MachineStaffCostRow> rows = new java.util.ArrayList<>();
        for (Map.Entry<Long, java.math.BigDecimal[]> e : opCl.entrySet()) {
            com.feros.api.entity.MachineAssignment ma = machines.get(e.getKey());
            com.feros.api.entity.Equipment eq = ma.getEquipment();
            java.math.BigDecimal op = e.getValue()[0], cl = e.getValue()[1];
            rows.add(MachineStaffCostRow.builder()
                    .machine(eq.getRegistrationNumber() != null ? eq.getRegistrationNumber() : eq.getSerialNumber())
                    .equipmentType(eq.getEquipmentType() != null ? eq.getEquipmentType().getName() : null)
                    .workOrderNumber(ma.getWorkOrder().getWoNumber())
                    .clientName(ma.getWorkOrder().getClient() != null ? ma.getWorkOrder().getClient().getClientName() : null)
                    .operatorCost(op).cleanerCost(cl).totalCost(op.add(cl))
                    .build());
        }
        return rows;
    }

    // ── 0. Vehicle Master ──────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<VehicleMasterRow> getVehicleMaster() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Vehicle> vehicles = vehicleRepository.findByTenantIdAndIsActiveTrue(tenantId);

        // Group active documents by vehicleId → (docTypeName → first active doc)
        Map<Long, Map<String, VehicleDocument>> docsByVehicle = documentRepository
                .findByTenantIdAndIsActiveTrue(tenantId)
                .stream()
                .collect(Collectors.groupingBy(
                        d -> d.getVehicle().getId(),
                        Collectors.toMap(
                                d -> d.getDocumentType().getName(),
                                d -> d,
                                (a, b) -> a
                        )
                ));

        return vehicles.stream().sorted(BY_VEHICLE_TYPE).map(v -> {
            Map<String, VehicleDocument> docs = docsByVehicle.getOrDefault(v.getId(), Map.of());

            VehicleDocument nationalPermit = docs.get("National Permit");
            VehicleDocument statePermit = docs.get("State Permit");

            VehicleDocument rc = docs.get("Registration Certificate (RC)");
            VehicleDocument insurance = docs.get("Insurance Certificate");
            VehicleDocument fitness = docs.get("Fitness Certificate");
            VehicleDocument puc = docs.get("Pollution Under Control (PUC)");
            VehicleDocument roadTax = docs.get("Road Tax Receipt");

            return VehicleMasterRow.builder()
                    .vehicleId(v.getId())
                    .registrationNumber(v.getRegistrationNumber())
                    .brand(v.getBrand() != null ? v.getBrand().getName() : null)
                    .model(v.getModel())
                    .vehicleType(v.getVehicleType() != null ? v.getVehicleType().getName() : null)
                    .fuelType(v.getFuelType() != null ? v.getFuelType().getName() : null)
                    .ownershipType(v.getOwnershipType() != null ? v.getOwnershipType().getName() : null)
                    .currentStatus(v.getCurrentStatus() != null ? v.getCurrentStatus().getStatusType().name() : null)
                    .capacityInTons(v.getCapacityInTons())
                    .grossVehicleWeight(v.getGrossVehicleWeight())
                    .manufactureYear(v.getManufactureYear())
                    .fuelTankCapacity(v.getFuelTankCapacity())
                    .chassisNumber(v.getChassisNumber())
                    .engineNumber(v.getEngineNumber())
                    .rcNumber(rc != null ? rc.getDocumentNumber() : null)
                    .rcExpiry(rc != null ? rc.getExpiryDate() : null)
                    .insuranceNumber(insurance != null ? insurance.getDocumentNumber() : null)
                    .insuranceExpiry(insurance != null ? insurance.getExpiryDate() : null)
                    .permitExpiry(nationalPermit != null ? nationalPermit.getExpiryDate()
                            : statePermit != null ? statePermit.getExpiryDate() : null)
                    .fitnessExpiry(fitness != null ? fitness.getExpiryDate() : null)
                    .pucNumber(puc != null ? puc.getDocumentNumber() : null)
                    .pucExpiry(puc != null ? puc.getExpiryDate() : null)
                    .roadTaxExpiry(roadTax != null ? roadTax.getExpiryDate() : null)
                    .isFinanced(v.getIsFinanced())
                    .financerName(v.getFinancerName())
                    .financeFrom(v.getFinanceStartDate())
                    .financeTo(v.getFinanceEndDate())
                    .isIot(v.getIsIot())
                    .build();
        }).toList();
    }

    // ── 1. Fleet Status ────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<FleetStatusRow> getFleetStatus(LocalDate date) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        // Past date → reconstruct each vehicle's status for that day from dated events.
        // Today (or null/future) → live current-status snapshot (unchanged behaviour below).
        if (date != null && date.isBefore(TimeUtil.today())) {
            return reconstructFleetStatus(tenantId, date);
        }

        // build vehicleId → inRepairType map from active services
        Map<Long, String> inRepairTypeByVehicle = vehicleServiceRepository
                .findByTenantIdAndIsActiveTrueAndStatusIn(tenantId, List.of(ServiceStatus.OPEN, ServiceStatus.IN_PROGRESS))
                .stream()
                .collect(Collectors.toMap(
                        s -> s.getVehicle().getId(),
                        s -> s.getTriggeredBy() == ServiceTriggeredBy.BREAKDOWN ? "BREAKDOWN" : "GENERAL",
                        (a, b) -> a // keep first if multiple active services
                ));
        return vehicleRepository.findByTenantIdAndIsActiveTrue(tenantId).stream()
                .sorted(BY_VEHICLE_TYPE)
                .map(v -> {
                    String status = v.getCurrentStatus() != null ? v.getCurrentStatus().getStatusType().name() : "UNKNOWN";
                    String vtName = v.getVehicleType() != null ? v.getVehicleType().getName() : "—";
                    String btName = v.getVehicleBodyType() != null ? v.getVehicleBodyType().getName() : vtName;
                    return FleetStatusRow.builder()
                            .vehicleId(v.getId())
                            .registrationNumber(v.getRegistrationNumber())
                            .vehicleType(vtName)
                            .vehicleBodyType(btName)
                            .currentStatus(status)
                            .inRepairType("IN_REPAIR".equals(status) ? inRepairTypeByVehicle.get(v.getId()) : null)
                            .tripScope(v.getTripScope() != null ? v.getTripScope().name() : null)
                            .build();
                })
                .toList();
    }

    // Rebuild fleet status for a PAST day from dated event tables (no per-day snapshot is stored).
    // ponytail: "Assigned" has no date history → those days fall into AVAILABLE; vehicles deactivated
    // since the date are excluded (uses today's active fleet). Upgrade to a daily snapshot table only
    // if either approximation starts misleading the numbers.
    // Precedence: Breakdown > In Service (IN_REPAIR) > On Trip > On Lease > Available.
    private List<FleetStatusRow> reconstructFleetStatus(Long tenantId, LocalDate date) {
        LocalDateTime startOfDay = date.atStartOfDay();
        LocalDateTime endOfDay = date.atTime(23, 59, 59);

        // On trip: an LR whose trip was in progress that day.
        java.util.Set<Long> onTrip = lrRepository.findOnTripBetween(tenantId, startOfDay, endOfDay).stream()
                .map(l -> l.getVehicleAllocation().getVehicle().getId())
                .collect(Collectors.toSet());

        // In service that day, split by trigger (breakdown-repair vs general maintenance).
        Map<Long, String> inRepairTypeByVehicle = new HashMap<>();
        for (VehicleService s : vehicleServiceRepository.findActiveOn(tenantId, date)) {
            inRepairTypeByVehicle.merge(s.getVehicle().getId(),
                    s.getTriggeredBy() == ServiceTriggeredBy.BREAKDOWN ? "BREAKDOWN" : "GENERAL",
                    (a, b) -> "BREAKDOWN".equals(a) ? a : b); // breakdown-repair wins if both exist
        }

        // Open breakdowns that day (a breakdown already in repair is handled by IN_REPAIR above).
        java.util.Set<Long> breakdown = breakdownRepository.findActiveOn(tenantId, startOfDay, endOfDay).stream()
                .map(b -> b.getVehicle().getId())
                .collect(Collectors.toSet());

        // On lease: standing driver/cleaner lease holders + non-closed shift-lease vehicles.
        java.util.Set<Long> leased = new java.util.HashSet<>(buildLeaseHolderByVehicle(tenantId, date, date).keySet());
        leased.addAll(buildLeaseCleanerHolderByVehicle(tenantId, date, date).keySet());
        leaseShiftAssignmentRepository.findOverlappingByTenantId(tenantId, date, date).stream()
                .filter(a -> a.getLeaseVehicleAssignment().getLease().getStatus() != com.feros.api.enums.LeaseStatus.CLOSED)
                .forEach(a -> leased.add(a.getLeaseVehicleAssignment().getVehicle().getId()));

        return vehicleRepository.findByTenantIdAndIsActiveTrue(tenantId).stream()
                .sorted(BY_VEHICLE_TYPE)
                .map(v -> {
                    Long id = v.getId();
                    String status;
                    String inRepairType = null;
                    if (breakdown.contains(id) && !inRepairTypeByVehicle.containsKey(id)) {
                        status = "BREAKDOWN";
                    } else if (inRepairTypeByVehicle.containsKey(id)) {
                        status = "IN_REPAIR";
                        inRepairType = inRepairTypeByVehicle.get(id);
                    } else if (onTrip.contains(id)) {
                        status = "ON_TRIP";
                    } else if (leased.contains(id)) {
                        status = "ON_LEASE";
                    } else {
                        status = "AVAILABLE";
                    }
                    String vtName = v.getVehicleType() != null ? v.getVehicleType().getName() : "—";
                    String btName = v.getVehicleBodyType() != null ? v.getVehicleBodyType().getName() : vtName;
                    return FleetStatusRow.builder()
                            .vehicleId(id)
                            .registrationNumber(v.getRegistrationNumber())
                            .vehicleType(vtName)
                            .vehicleBodyType(btName)
                            .currentStatus(status)
                            .inRepairType(inRepairType)
                            .tripScope(v.getTripScope() != null ? v.getTripScope().name() : null)
                            .build();
                })
                .toList();
    }

    // Per-vehicle day-bucketing over a date range (powers the Fleet Status Summary).
    // Each vehicle-day lands in exactly one bucket using the same precedence as the Detail
    // historical view: Breakdown/In-service > In-transit > On-Lease > Assigned > Available.
    // ponytail: "Assigned" (booked but not loaded) has no date history, so it's detected only
    // from the LIVE status on today's slice; on past days such vehicles fall into Available.
    // Add a daily snapshot table only if that approximation starts misleading the office.
    @Override
    @Transactional(readOnly = true)
    public List<FleetUtilizationRow> getFleetUtilization(LocalDate start, LocalDate end) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        int totalDays = (int) (end.toEpochDay() - start.toEpochDay() + 1);
        LocalDateTime startDt = start.atStartOfDay();
        LocalDateTime endDt = end.atTime(LocalTime.MAX);

        // Per-vehicle day-sets for each state, clamped to [start, end].
        Map<Long, java.util.Set<LocalDate>> tripDays = new HashMap<>();
        for (var l : lrRepository.findOnTripBetween(tenantId, startDt, endDt)) {
            addDays(tripDays, l.getVehicleAllocation().getVehicle().getId(),
                    l.getLoadedAt().toLocalDate(),
                    l.getDeliveredAt() != null ? l.getDeliveredAt().toLocalDate() : end, start, end);
        }
        Map<Long, java.util.Set<LocalDate>> breakdownDays = new HashMap<>();
        for (var b : breakdownRepository.findActiveOn(tenantId, startDt, endDt)) {
            addDays(breakdownDays, b.getVehicle().getId(),
                    b.getBreakdownDate().toLocalDate(),
                    b.getResolvedAt() != null ? b.getResolvedAt().toLocalDate() : end, start, end);
        }
        for (VehicleService s : vehicleServiceRepository.findActiveInRange(tenantId, start, end)) {
            addDays(breakdownDays, s.getVehicle().getId(), s.getServiceDate(),
                    s.getCompletedDate() != null ? s.getCompletedDate() : end, start, end);
        }
        Map<Long, java.util.Set<LocalDate>> leaseDays = new HashMap<>();
        for (var sp : buildLeaseDriverSpans(tenantId, start, end))
            addDays(leaseDays, sp.vehicleId(), sp.from(), sp.to() != null ? sp.to() : end, start, end);
        for (var sp : buildLeaseCleanerSpans(tenantId, start, end))
            addDays(leaseDays, sp.vehicleId(), sp.from(), sp.to() != null ? sp.to() : end, start, end);
        for (var a : leaseShiftAssignmentRepository.findOverlappingByTenantId(tenantId, start, end)) {
            if (a.getLeaseVehicleAssignment().getLease().getStatus() != com.feros.api.enums.LeaseStatus.CLOSED) {
                LocalDate d = a.getWorkDate();
                if (!d.isBefore(start) && !d.isAfter(end))
                    leaseDays.computeIfAbsent(a.getLeaseVehicleAssignment().getVehicle().getId(),
                            k -> new java.util.HashSet<>()).add(d);
            }
        }

        List<Vehicle> vehicles = vehicleRepository.findByTenantIdAndIsActiveTrue(tenantId);

        // Assigned is live-only: flag vehicles whose current status is ASSIGNED, applied to today's slice.
        LocalDate today = TimeUtil.today();
        boolean rangeIncludesToday = !today.isBefore(start) && !today.isAfter(end);
        java.util.Set<Long> assignedToday = new java.util.HashSet<>();
        if (rangeIncludesToday) {
            for (Vehicle v : vehicles) {
                if (v.getCurrentStatus() != null
                        && "ASSIGNED".equals(v.getCurrentStatus().getStatusType().name()))
                    assignedToday.add(v.getId());
            }
        }

        return vehicles.stream()
                .sorted(BY_VEHICLE_TYPE)
                .map(v -> {
                    Long id = v.getId();
                    int assigned = 0, inTransit = 0, breakdown = 0, onLease = 0, available = 0;
                    for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                        if (has(breakdownDays, id, d)) breakdown++;
                        else if (has(tripDays, id, d)) inTransit++;
                        else if (has(leaseDays, id, d)) onLease++;
                        else if (d.equals(today) && assignedToday.contains(id)) assigned++;
                        else available++;
                    }
                    String vtName = v.getVehicleType() != null ? v.getVehicleType().getName() : "—";
                    String btName = v.getVehicleBodyType() != null ? v.getVehicleBodyType().getName() : vtName;
                    return FleetUtilizationRow.builder()
                            .vehicleId(id)
                            .registrationNumber(v.getRegistrationNumber())
                            .vehicleType(vtName)
                            .vehicleBodyType(btName)
                            .totalDays(totalDays)
                            .assignedDays(assigned)
                            .inTransitDays(inTransit)
                            .breakdownDays(breakdown)
                            .onLeaseDays(onLease)
                            .availableDays(available)
                            .build();
                })
                .toList();
    }

    // Add every day in [from, to] (clamped to [start, end]) to the vehicle's day-set.
    private static void addDays(Map<Long, java.util.Set<LocalDate>> map, Long id,
                                LocalDate from, LocalDate to, LocalDate start, LocalDate end) {
        LocalDate f = from.isBefore(start) ? start : from;
        LocalDate t = to.isAfter(end) ? end : to;
        if (t.isBefore(f)) return;
        java.util.Set<LocalDate> set = map.computeIfAbsent(id, k -> new java.util.HashSet<>());
        for (LocalDate d = f; !d.isAfter(t); d = d.plusDays(1)) set.add(d);
    }

    private static boolean has(Map<Long, java.util.Set<LocalDate>> map, Long id, LocalDate d) {
        java.util.Set<LocalDate> s = map.get(id);
        return s != null && s.contains(d);
    }

    // ── 2. Fuel & Mileage ─────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<FuelMileageRow> getFuelMileage(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = endDate.atTime(LocalTime.MAX);

        List<Vehicle> vehicles = vehicleRepository.findByTenantIdAndIsActiveTrue(tenantId);
        List<VehicleFuelLog> logs = fuelLogRepository.findByTenantIdAndDateRange(tenantId, start, end);
        List<VehicleMeterReading> readings = meterReadingRepository.findByTenantIdAndDateRange(tenantId, start, end);

        Map<Long, List<VehicleFuelLog>> logsByVehicle = logs.stream()
                .collect(Collectors.groupingBy(f -> f.getVehicle().getId()));
        Map<Long, List<VehicleMeterReading>> readingsByVehicle = readings.stream()
                .collect(Collectors.groupingBy(m -> m.getVehicle().getId()));

        return vehicles.stream()
                .filter(v -> !logsByVehicle.getOrDefault(v.getId(), List.of()).isEmpty())
                .sorted(BY_VEHICLE_TYPE).map(v -> {
            List<VehicleFuelLog> vLogs = logsByVehicle.getOrDefault(v.getId(), List.of());
            List<VehicleMeterReading> vReadings = readingsByVehicle.getOrDefault(v.getId(), List.of());

            BigDecimal totalLitres = vLogs.stream()
                    .map(VehicleFuelLog::getLitresFilled)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal totalCost = vLogs.stream()
                    .map(VehicleFuelLog::getTotalCost)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal openOdo = vReadings.stream()
                    .map(VehicleMeterReading::getReadingKm)
                    .min(Comparator.naturalOrder())
                    .orElse(null);
            BigDecimal closeOdo = vReadings.stream()
                    .map(VehicleMeterReading::getReadingKm)
                    .max(Comparator.naturalOrder())
                    .orElse(null);

            BigDecimal totalKm = (openOdo != null && closeOdo != null)
                    ? closeOdo.subtract(openOdo).max(BigDecimal.ZERO)
                    : null;

            BigDecimal mileage = null;
            if (totalKm != null && totalLitres.compareTo(BigDecimal.ZERO) > 0) {
                mileage = totalKm.divide(totalLitres, 2, RoundingMode.HALF_UP);
            }

            return FuelMileageRow.builder()
                    .vehicleId(v.getId())
                    .registrationNumber(v.getRegistrationNumber())
                    .vehicleType(v.getVehicleType() != null ? v.getVehicleType().getName() : "—")
                    .fillCount(vLogs.size())
                    .totalLitresFilled(totalLitres)
                    .totalFuelCost(totalCost)
                    .openingOdometer(openOdo)
                    .closingOdometer(closeOdo)
                    .totalKm(totalKm)
                    .mileageKmPerLitre(mileage)
                    .build();
        }).toList();
    }

    // ── 4. Breakdown Report ───────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<BreakdownReportRow> getBreakdowns(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return breakdownRepository.findActiveInRange(tenantId, startDate, endDate).stream()
                .sorted(Comparator.comparing(VehicleBreakdown::getVehicle, BY_VEHICLE_TYPE)
                        .thenComparing(VehicleBreakdown::getBreakdownDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(b -> {
                    Long daysLost = null;
                    if (b.getResolvedAt() != null) {
                        daysLost = Math.max(0L, ChronoUnit.DAYS.between(
                                b.getBreakdownDate().toLocalDate(),
                                b.getResolvedAt().toLocalDate()));
                    }
                    return BreakdownReportRow.builder()
                            .vehicleId(b.getVehicle().getId())
                            .registrationNumber(b.getVehicle().getRegistrationNumber())
                            .vehicleType(b.getVehicle().getVehicleType() != null
                                    ? b.getVehicle().getVehicleType().getName() : "—")
                            .breakdownDate(b.getBreakdownDate())
                            .location(b.getLocation())
                            .breakdownType(b.getBreakdownType().name())
                            .reason(b.getReason())
                            .status(b.getStatus().name())
                            .daysLost(daysLost)
                            .reportedBy(b.getReportedBy() != null ? b.getReportedBy().getName() : "—")
                            .build();
                })
                .toList();
    }

    // ── 5. Document Expiry ────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<DocumentExpiryRow> getDocumentExpiry(int days) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDate today = TimeUtil.today();

        return documentRepository.findByTenantIdAndIsActiveTrue(tenantId).stream()
                .filter(d -> d.getExpiryDate() != null)
                .sorted(Comparator.comparing(VehicleDocument::getVehicle, BY_VEHICLE_TYPE)
                        .thenComparing(VehicleDocument::getExpiryDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(d -> {
                    long daysLeft = ChronoUnit.DAYS.between(today, d.getExpiryDate());
                    String status = daysLeft < 0 ? "RED" : daysLeft <= days ? "AMBER" : "GREEN";
                    return DocumentExpiryRow.builder()
                            .vehicleId(d.getVehicle().getId())
                            .registrationNumber(d.getVehicle().getRegistrationNumber())
                            .vehicleType(d.getVehicle().getVehicleType() != null
                                    ? d.getVehicle().getVehicleType().getName() : "—")
                            .documentType(d.getDocumentType().getName())
                            .documentNumber(d.getDocumentNumber())
                            .issueDate(d.getIssueDate())
                            .expiryDate(d.getExpiryDate())
                            .issuerName(d.getIssuerName())
                            .cost(d.getCost())
                            .paidOn(d.getPaidOn())
                            .daysLeft(daysLeft)
                            .expiryStatus(status)
                            .build();
                })
                .toList();
    }

    // ── 6. Maintenance & Service ──────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<MaintenanceServiceRow> getMaintenanceService(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<VehicleService> services = vehicleServiceRepository
                .findActiveInRange(tenantId, startDate, endDate);

        // Total Cost = labour/estimate (service.totalCost) + parts issued from inventory — mirrors the
        // Maintenance Cost summary so a parts-only in-house repair shows its real cost, not ₹0.
        Map<Long, BigDecimal> partsCostByServiceId = partsCostByService(services);
        Map<Long, String> partsListByServiceId = partsListByService(services);

        return services
                .stream()
                .sorted(Comparator.comparing(VehicleService::getVehicle, BY_VEHICLE_TYPE)
                        .thenComparing(VehicleService::getServiceDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(s -> {
                    BigDecimal serviceCost = s.getTotalCost() != null ? s.getTotalCost() : BigDecimal.ZERO;
                    BigDecimal partsCost = partsCostByServiceId.getOrDefault(s.getId(), BigDecimal.ZERO);
                    return MaintenanceServiceRow.builder()
                        .vehicleId(s.getVehicle().getId())
                        .registrationNumber(s.getVehicle().getRegistrationNumber())
                        .vehicleType(s.getVehicle().getVehicleType() != null
                                ? s.getVehicle().getVehicleType().getName() : "—")
                        .serviceNumber(s.getServiceNumber())
                        .serviceDate(s.getServiceDate())
                        .completedDate(s.getCompletedDate())
                        .serviceType(s.getServiceType().name())
                        .triggeredBy(s.getTriggeredBy().name())
                        .reason(resolveServiceReason(s))
                        .reportedBy(resolveServiceReporter(s))
                        .technician(resolveServiceTechnicians(s))
                        .taskCount(s.getTasks() != null ? s.getTasks().size() : 0)
                        .serviceCost(serviceCost)
                        .sparePartsCost(partsCost)
                        .sparePartsList(partsListByServiceId.getOrDefault(s.getId(), null))
                        .totalCost(serviceCost.add(partsCost))
                        .status(s.getStatus().name())
                        .vendorName(s.getVendorName())
                        .nextServiceDueOdometer(s.getDueAtOdometer())
                        .raisedAt(s.getCreatedAt())
                        .startedAt(s.getStartedAt())
                        .completedAt(s.getCompletedAt())
                        .durationLabel(resolveServiceDuration(s))
                        .build();
                })
                .toList();
    }

    // Reported by = breakdown reporter when breakdown-triggered; manual/scheduled services store no reporter.
    private String resolveServiceReporter(com.feros.api.entity.VehicleService s) {
        if (s.getBreakdown() != null && s.getBreakdown().getReportedBy() != null) {
            return s.getBreakdown().getReportedBy().getName();
        }
        return null;
    }

    // Distinct assigned mechanics across the service's tasks, in task order. (lazy mechanic load is fine
    // at report scale; fetch-join if it ever shows in slow logs)
    private String resolveServiceTechnicians(com.feros.api.entity.VehicleService s) {
        if (s.getTasks() == null || s.getTasks().isEmpty()) return null;
        String names = s.getTasks().stream()
                .map(com.feros.api.entity.VehicleServiceTask::getAssignedMechanic)
                .filter(Objects::nonNull)
                .map(com.feros.api.entity.User::getName)
                .filter(n -> n != null && !n.isBlank())
                .distinct()
                .collect(Collectors.joining(", "));
        return names.isBlank() ? null : names;
    }

    // Reason = breakdown reason text when breakdown-triggered, else free-text notes. (lazy breakdown
    // load is fine at report scale; fetch-join if it ever shows in slow logs)
    private String resolveServiceReason(com.feros.api.entity.VehicleService s) {
        if (s.getBreakdown() != null && s.getBreakdown().getReason() != null
                && !s.getBreakdown().getReason().isBlank()) {
            return s.getBreakdown().getReason();
        }
        return s.getNotes() != null && !s.getNotes().isBlank() ? s.getNotes() : null;
    }

    // Flow duration. Prefer true Started→Completed (hour-level, forward-looking). When startedAt is
    // missing (back-dated / direct OPEN→Complete), fall back to a day-level Raised→Completed estimate
    // marked with "~". Returns null when not completed or no end timestamp exists.
    private String resolveServiceDuration(com.feros.api.entity.VehicleService s) {
        java.time.LocalDateTime end = s.getCompletedAt();
        if (end == null && s.getCompletedDate() != null) {
            end = s.getCompletedDate().atTime(java.time.LocalTime.NOON); // historical: no completion time stored
        }
        if (end == null) return null; // not completed

        if (s.getStartedAt() != null && s.getCompletedAt() != null) {
            return formatDuration(java.time.Duration.between(s.getStartedAt(), s.getCompletedAt()), false);
        }
        if (s.getCreatedAt() != null) {
            return formatDuration(java.time.Duration.between(s.getCreatedAt(), end), true);
        }
        return null;
    }

    public static String formatDuration(java.time.Duration d, boolean estimate) {
        if (d.isNegative()) d = java.time.Duration.ZERO;
        long days = d.toDays();
        long hours = d.toHoursPart();
        long mins = d.toMinutesPart();
        String label;
        if (days > 0) label = hours > 0 ? days + "d " + hours + "h" : days + "d";
        else if (hours > 0) label = mins > 0 ? hours + "h " + mins + "m" : hours + "h";
        else label = mins + "m";
        return estimate ? "~" + label : label;
    }

    // ══ Equipment mirrors of the vehicle report set ════════════════════════════
    // Equipment identity = serial no. (owned) or registration no. (rented). Sorted by
    // equipment-type name then that label. Date-range reports filter in-memory: fine at
    // report scale. ponytail: add repo-level date queries only if these show in slow logs.

    private static final java.util.Comparator<com.feros.api.entity.Equipment> BY_EQUIP_TYPE =
            java.util.Comparator.comparing(
                    (com.feros.api.entity.Equipment e) -> e.getEquipmentType() != null ? e.getEquipmentType().getName() : "~",
                    String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(ReportServiceImpl::equipIdentity, String.CASE_INSENSITIVE_ORDER);

    private static String equipIdentity(com.feros.api.entity.Equipment e) {
        if (e.getRegistrationNumber() != null && !e.getRegistrationNumber().isBlank()) return e.getRegistrationNumber();
        return e.getSerialNumber() != null ? e.getSerialNumber() : "";
    }

    private static String equipTypeName(com.feros.api.entity.Equipment e) {
        return e.getEquipmentType() != null ? e.getEquipmentType().getName() : "—";
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentMasterRow> getEquipmentMaster() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return equipmentRepository.findByTenantId(tenantId).stream()
                .filter(e -> Boolean.TRUE.equals(e.getIsActive()))
                .sorted(BY_EQUIP_TYPE)
                .map(e -> {
                    var type = e.getEquipmentType();
                    var model = type != null ? type.getModel() : null;
                    var make = model != null ? model.getMake() : null;
                    return EquipmentMasterRow.builder()
                            .equipmentId(e.getId())
                            .serialNumber(e.getSerialNumber())
                            .registrationNumber(e.getRegistrationNumber())
                            .make(make != null ? make.getName() : null)
                            .model(model != null ? model.getName() : null)
                            .equipmentType(type != null ? type.getName() : null)
                            .fuelType(e.getFuelType())
                            .ownershipType(e.getOwnershipType() != null ? e.getOwnershipType().name() : null)
                            .workStatus(e.getWorkStatus() != null ? e.getWorkStatus().name() : null)
                            .meterType(e.getMeterType() != null ? e.getMeterType().name() : null)
                            .currentMeterReading(e.getCurrentMeterReading())
                            .manufactureYear(e.getManufactureYear())
                            .fuelTankCapacity(e.getFuelTankCapacity())
                            .chassisNumber(e.getChassisNumber())
                            .engineNumber(e.getEngineNumber())
                            .isFinanced(e.getIsFinanced())
                            .financerName(e.getFinancerName())
                            .financeFrom(e.getFinanceStartDate())
                            .financeTo(e.getFinanceEndDate())
                            .hiredFrom(e.getHiredFrom())
                            .hireStartDate(e.getHireStartDate())
                            .hireEndDate(e.getHireEndDate())
                            .hireRate(e.getHireRate())
                            .hireRateUnit(e.getHireRateUnit() != null ? e.getHireRateUnit().name() : null)
                            .build();
                })
                .toList();
    }

    // Live snapshot of each machine's work status + the work order it is currently deployed on.
    // ponytail: live-only (reads Equipment.workStatus). Past-date reconstruction is a later add,
    // mirroring how vehicle fleet-status gained historical support as its own enhancement.
    @Override
    @Transactional(readOnly = true)
    public List<EquipmentFleetStatusRow> getEquipmentFleetStatus() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return equipmentRepository.findByTenantId(tenantId).stream()
                .filter(e -> Boolean.TRUE.equals(e.getIsActive()))
                .sorted(BY_EQUIP_TYPE)
                .map(e -> {
                    var type = e.getEquipmentType();
                    var model = type != null ? type.getModel() : null;
                    var make = model != null ? model.getMake() : null;
                    String woNumber = null, clientName = null, site = null;
                    var active = machineAssignmentRepository.findFirstByEquipmentIdAndIsActiveTrue(e.getId());
                    if (active.isPresent() && active.get().getWorkOrder() != null) {
                        var wo = active.get().getWorkOrder();
                        woNumber = wo.getWoNumber();
                        clientName = wo.getClient() != null ? wo.getClient().getClientName() : null;
                        site = wo.getSite();
                    }
                    return EquipmentFleetStatusRow.builder()
                            .equipmentId(e.getId())
                            .serialNumber(e.getSerialNumber())
                            .registrationNumber(e.getRegistrationNumber())
                            .equipmentType(type != null ? type.getName() : "—")
                            .make(make != null ? make.getName() : null)
                            .model(model != null ? model.getName() : null)
                            .workStatus(e.getWorkStatus() != null ? e.getWorkStatus().name() : "UNKNOWN")
                            .currentMeterReading(e.getCurrentMeterReading())
                            .meterType(e.getMeterType() != null ? e.getMeterType().name() : null)
                            .workOrderNumber(woNumber)
                            .clientName(clientName)
                            .site(site)
                            .build();
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentFuelHmrRow> getEquipmentFuelHmr(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = endDate.atTime(LocalTime.MAX);

        return equipmentRepository.findByTenantId(tenantId).stream()
                .filter(e -> Boolean.TRUE.equals(e.getIsActive()))
                .sorted(BY_EQUIP_TYPE)
                .map(e -> {
                    List<com.feros.api.entity.EquipmentFuelLog> logs = equipmentFuelLogRepository
                            .findByEquipmentIdAndTenantIdOrderByFillDateDescIdDesc(e.getId(), tenantId).stream()
                            .filter(f -> f.getFillDate() != null
                                    && !f.getFillDate().isBefore(startDate) && !f.getFillDate().isAfter(endDate))
                            .toList();
                    List<com.feros.api.entity.EquipmentMeterReading> readings = equipmentMeterReadingRepository
                            .findByEquipmentIdAndTenantIdOrderByReadingDateDescIdDesc(e.getId(), tenantId).stream()
                            .filter(m -> m.getReadingDate() != null
                                    && !m.getReadingDate().isBefore(start) && !m.getReadingDate().isAfter(end))
                            .toList();

                    BigDecimal totalLitres = logs.stream()
                            .map(com.feros.api.entity.EquipmentFuelLog::getLitresFilled)
                            .filter(java.util.Objects::nonNull)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal totalCost = logs.stream()
                            .map(com.feros.api.entity.EquipmentFuelLog::getTotalCost)
                            .filter(java.util.Objects::nonNull)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);

                    // HMR span from both fuel-fill readings and dedicated meter readings in the window.
                    java.util.stream.Stream<BigDecimal> hmrPoints = java.util.stream.Stream.concat(
                            logs.stream().map(com.feros.api.entity.EquipmentFuelLog::getHmrAtFill),
                            readings.stream().map(com.feros.api.entity.EquipmentMeterReading::getReadingValue))
                            .filter(java.util.Objects::nonNull);
                    List<BigDecimal> hmrs = hmrPoints.toList();
                    BigDecimal openHmr = hmrs.stream().min(Comparator.naturalOrder()).orElse(null);
                    BigDecimal closeHmr = hmrs.stream().max(Comparator.naturalOrder()).orElse(null);
                    BigDecimal totalHours = (openHmr != null && closeHmr != null)
                            ? closeHmr.subtract(openHmr).max(BigDecimal.ZERO) : null;

                    BigDecimal lph = null;
                    if (totalHours != null && totalHours.compareTo(BigDecimal.ZERO) > 0
                            && totalLitres.compareTo(BigDecimal.ZERO) > 0) {
                        lph = totalLitres.divide(totalHours, 2, RoundingMode.HALF_UP);
                    }

                    return EquipmentFuelHmrRow.builder()
                            .equipmentId(e.getId())
                            .serialNumber(e.getSerialNumber())
                            .registrationNumber(e.getRegistrationNumber())
                            .equipmentType(equipTypeName(e))
                            .meterType(e.getMeterType() != null ? e.getMeterType().name() : null)
                            .fillCount(logs.size())
                            .totalLitresFilled(totalLitres)
                            .totalFuelCost(totalCost)
                            .openingHmr(openHmr)
                            .closingHmr(closeHmr)
                            .totalHours(totalHours)
                            .litresPerHour(lph)
                            .build();
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentBreakdownRow> getEquipmentBreakdowns(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = endDate.atTime(LocalTime.MAX);
        return equipmentBreakdownRepository.findByTenantIdAndIsActiveTrueOrderByCreatedAtDesc(tenantId).stream()
                .filter(b -> b.getBreakdownDate() != null
                        && !b.getBreakdownDate().isBefore(start) && !b.getBreakdownDate().isAfter(end))
                .sorted(Comparator.comparing(com.feros.api.entity.EquipmentBreakdown::getEquipment, BY_EQUIP_TYPE)
                        .thenComparing(com.feros.api.entity.EquipmentBreakdown::getBreakdownDate,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .map(b -> {
                    Long daysLost = null;
                    if (b.getResolvedAt() != null) {
                        daysLost = Math.max(0L, ChronoUnit.DAYS.between(
                                b.getBreakdownDate().toLocalDate(), b.getResolvedAt().toLocalDate()));
                    }
                    var e = b.getEquipment();
                    return EquipmentBreakdownRow.builder()
                            .equipmentId(e.getId())
                            .serialNumber(e.getSerialNumber())
                            .registrationNumber(e.getRegistrationNumber())
                            .equipmentType(equipTypeName(e))
                            .breakdownDate(b.getBreakdownDate().toLocalDate())
                            .location(b.getLocation())
                            .reason(b.getReason())
                            .status(b.getStatus() != null ? b.getStatus().name() : null)
                            .daysLost(daysLost)
                            .reportedBy(b.getReportedBy() != null ? b.getReportedBy().getName() : "—")
                            .workOrderNumber(b.getWorkOrder() != null ? b.getWorkOrder().getWoNumber() : null)
                            .build();
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentDocumentExpiryRow> getEquipmentDocumentExpiry(int days) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDate today = TimeUtil.today();
        // Repo cutoff finder uses a fixed window; pull a wide window then classify client-side so the
        // GREEN bucket (valid, beyond cutoff) is also present, matching the vehicle report's behaviour.
        return equipmentDocumentRepository
                .findByTenantIdAndIsActiveTrueAndExpiryDateLessThanEqualOrderByExpiryDateAsc(
                        tenantId, today.plusYears(50)).stream()
                .filter(d -> d.getExpiryDate() != null)
                .sorted(Comparator.comparing(com.feros.api.entity.EquipmentDocument::getEquipment, BY_EQUIP_TYPE)
                        .thenComparing(com.feros.api.entity.EquipmentDocument::getExpiryDate,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .map(d -> {
                    long daysLeft = ChronoUnit.DAYS.between(today, d.getExpiryDate());
                    String status = daysLeft < 0 ? "RED" : daysLeft <= days ? "AMBER" : "GREEN";
                    var e = d.getEquipment();
                    return EquipmentDocumentExpiryRow.builder()
                            .equipmentId(e.getId())
                            .serialNumber(e.getSerialNumber())
                            .registrationNumber(e.getRegistrationNumber())
                            .equipmentType(equipTypeName(e))
                            .documentType(d.getDocumentType() != null ? d.getDocumentType().getName() : null)
                            .documentNumber(d.getDocumentNumber())
                            .issueDate(d.getIssueDate())
                            .expiryDate(d.getExpiryDate())
                            .issuerName(d.getIssuerName())
                            .cost(d.getCost())
                            .paidOn(d.getPaidOn())
                            .daysLeft(daysLeft)
                            .expiryStatus(status)
                            .build();
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<EquipmentMaintenanceRow> getEquipmentMaintenance(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return equipmentServiceRepository.findByTenantIdAndIsActiveTrueOrderByCreatedAtDesc(tenantId).stream()
                .filter(s -> s.getServiceDate() != null
                        && !s.getServiceDate().isBefore(startDate) && !s.getServiceDate().isAfter(endDate))
                .sorted(Comparator.comparing(com.feros.api.entity.EquipmentServiceRecord::getEquipment, BY_EQUIP_TYPE)
                        .thenComparing(com.feros.api.entity.EquipmentServiceRecord::getServiceDate,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .map(s -> {
                    var e = s.getEquipment();
                    return EquipmentMaintenanceRow.builder()
                            .equipmentId(e.getId())
                            .serialNumber(e.getSerialNumber())
                            .registrationNumber(e.getRegistrationNumber())
                            .equipmentType(equipTypeName(e))
                            .serviceNumber(s.getServiceNumber())
                            .serviceDate(s.getServiceDate())
                            .completedDate(s.getCompletedDate())
                            .serviceType(s.getServiceType() != null ? s.getServiceType().name() : null)
                            .triggeredBy(s.getTriggeredBy() != null ? s.getTriggeredBy().name() : null)
                            .reason(s.getNotes() != null && !s.getNotes().isBlank() ? s.getNotes() : null)
                            .taskCount(s.getTasks() != null ? s.getTasks().size() : 0)
                            .totalCost(s.getTotalCost())
                            .status(s.getStatus() != null ? s.getStatus().name() : null)
                            .vendorName(s.getVendorName())
                            .hmrAtService(s.getHmrAtService())
                            .dueAtHmr(s.getDueAtHmr())
                            .downtimeHours(s.getDowntimeHours())
                            .build();
                })
                .toList();
    }

    // ══ Work-order POV reports ══════════════════════════════════════════════════
    // Per-WO daily-log / invoice fan-out runs one query per work order. ponytail: fine at
    // report scale; batch with an IN-query only if a tenant's WO count makes it show in slow logs.

    private static final java.util.Set<com.feros.api.enums.WorkOrderStatus> WO_TERMINAL = java.util.Set.of(
            com.feros.api.enums.WorkOrderStatus.COMPLETED,
            com.feros.api.enums.WorkOrderStatus.INVOICED,
            com.feros.api.enums.WorkOrderStatus.CANCELLED);

    @Override
    @Transactional(readOnly = true)
    public List<WorkOrderRegisterRow> getWorkOrderRegister() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDate today = TimeUtil.today();
        return workOrderRepository.findByTenant_IdAndIsActiveTrueOrderByStartDateDesc(tenantId).stream()
                .map(w -> {
                    boolean terminal = WO_TERMINAL.contains(w.getStatus());
                    Long daysRemaining = (!terminal && w.getEndDate() != null)
                            ? ChronoUnit.DAYS.between(today, w.getEndDate()) : null;
                    return WorkOrderRegisterRow.builder()
                            .woId(w.getId())
                            .woNumber(w.getWoNumber())
                            .clientName(w.getClient() != null ? w.getClient().getClientName() : null)
                            .site(w.getSite())
                            .workOrderType(w.getWorkOrderType() != null ? w.getWorkOrderType().name() : null)
                            .status(w.getStatus() != null ? w.getStatus().name() : null)
                            .startDate(w.getStartDate())
                            .endDate(w.getEndDate())
                            .machineCount((int) machineAssignmentRepository.countByWorkOrderId(w.getId()))
                            .mobilizationCharge(w.getMobilizationCharge())
                            .demobilizationCharge(w.getDemobilizationCharge())
                            .agreedJobAmount(w.getAgreedJobAmount())
                            .gstPercent(w.getGstPercent())
                            .retentionPercent(w.getRetentionPercent())
                            .tdsPercent(w.getTdsPercent())
                            .billingCycleMonths(w.getBillingCycleMonths())
                            .daysRemaining(daysRemaining)
                            .overdue(daysRemaining != null && daysRemaining < 0)
                            .build();
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<WorkOrderUtilizationRow> getWorkOrderUtilization(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<WorkOrderUtilizationRow> rows = new java.util.ArrayList<>();
        for (var w : workOrderRepository.findByTenant_IdAndIsActiveTrueOrderByStartDateDesc(tenantId)) {
            var logs = equipmentDailyLogRepository.findByWorkOrderIdAndLogDateBetween(w.getId(), startDate, endDate);
            if (logs.isEmpty()) continue; // only WOs with activity in the window
            BigDecimal working = sumField(logs, com.feros.api.entity.EquipmentDailyLog::getWorkingHours);
            BigDecimal idle = sumField(logs, com.feros.api.entity.EquipmentDailyLog::getIdleHours);
            BigDecimal standby = sumField(logs, com.feros.api.entity.EquipmentDailyLog::getStandbyHours);
            BigDecimal breakdown = sumField(logs, com.feros.api.entity.EquipmentDailyLog::getBreakdownHours);
            BigDecimal total = working.add(idle).add(standby).add(breakdown);
            BigDecimal util = total.compareTo(BigDecimal.ZERO) > 0
                    ? working.multiply(BigDecimal.valueOf(100)).divide(total, 1, RoundingMode.HALF_UP) : null;
            Integer threshold = w.getBreakdownPenaltyThresholdHours();
            boolean breached = threshold != null && breakdown.compareTo(BigDecimal.valueOf(threshold)) > 0;
            rows.add(WorkOrderUtilizationRow.builder()
                    .woId(w.getId())
                    .woNumber(w.getWoNumber())
                    .clientName(w.getClient() != null ? w.getClient().getClientName() : null)
                    .daysLogged(logs.size())
                    .workingHours(working).idleHours(idle).standbyHours(standby).breakdownHours(breakdown)
                    .totalHours(total)
                    .utilizationPct(util)
                    .penaltyThresholdHours(threshold)
                    .penaltyBreached(breached)
                    .build());
        }
        return rows;
    }

    private static BigDecimal sumField(List<com.feros.api.entity.EquipmentDailyLog> logs,
                                       java.util.function.Function<com.feros.api.entity.EquipmentDailyLog, BigDecimal> f) {
        return logs.stream().map(f).filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // Reuses EquipmentReceivablesService.getSummary per WO for money figures (identical to the per-WO
    // receivables drawer — single source of truth) + a second invoice read for due-date aging.
    @Override
    @Transactional(readOnly = true)
    public List<WorkOrderReceivableRow> getWorkOrderReceivables() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDate today = TimeUtil.today();
        List<WorkOrderReceivableRow> rows = new java.util.ArrayList<>();
        for (var w : workOrderRepository.findByTenant_IdAndIsActiveTrueOrderByStartDateDesc(tenantId)) {
            var summary = equipmentReceivablesService.getSummary(w.getId());
            if (summary.getInvoices() == null || summary.getInvoices().isEmpty()) continue; // only billed WOs

            // Oldest unpaid invoice due date (SENT / PARTIALLY_PAID carry an outstanding balance).
            LocalDate oldestDue = equipmentInvoiceRepository.findByWorkOrderViaItems(tenantId, w.getId()).stream()
                    .filter(i -> i.getStatus() == com.feros.api.enums.EquipmentInvoiceStatus.SENT
                            || i.getStatus() == com.feros.api.enums.EquipmentInvoiceStatus.PARTIALLY_PAID)
                    .map(com.feros.api.entity.EquipmentInvoice::getDueDate)
                    .filter(java.util.Objects::nonNull)
                    .min(Comparator.naturalOrder())
                    .orElse(null);
            Long daysOverdue = (oldestDue != null && today.isAfter(oldestDue))
                    ? ChronoUnit.DAYS.between(oldestDue, today) : null;

            rows.add(WorkOrderReceivableRow.builder()
                    .woId(w.getId())
                    .woNumber(w.getWoNumber())
                    .clientName(w.getClient() != null ? w.getClient().getClientName() : null)
                    .invoiceCount(summary.getInvoices().size())
                    .grossBilled(summary.getGrossBilled())
                    .totalReceived(summary.getTotalReceived())
                    .retentionHeld(summary.getRetentionHeld())
                    .totalAdvances(summary.getTotalAdvances())
                    .balanceDue(summary.getBalanceDue())
                    .oldestUnpaidDueDate(oldestDue)
                    .daysOverdue(daysOverdue)
                    .agingBucket(agingBucket(daysOverdue))
                    .build());
        }
        return rows;
    }

    private static String agingBucket(Long daysOverdue) {
        if (daysOverdue == null || daysOverdue <= 0) return "CURRENT";
        if (daysOverdue <= 30) return "0-30";
        if (daysOverdue <= 60) return "31-60";
        if (daysOverdue <= 90) return "61-90";
        return "90+";
    }

    @Override
    @Transactional(readOnly = true)
    public List<DailyMachineRegisterRow> getDailyMachineRegister(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<DailyMachineRegisterRow> rows = new java.util.ArrayList<>();
        for (var w : workOrderRepository.findByTenant_IdAndIsActiveTrueOrderByStartDateDesc(tenantId)) {
            String woNumber = w.getWoNumber();
            String clientName = w.getClient() != null ? w.getClient().getClientName() : null;
            for (var log : equipmentDailyLogRepository.findByWorkOrderIdAndLogDateBetween(w.getId(), startDate, endDate)) {
                var eq = log.getMachineAssignment() != null ? log.getMachineAssignment().getEquipment() : null;
                rows.add(DailyMachineRegisterRow.builder()
                        .logDate(log.getLogDate())
                        .machine(eq != null ? equipIdentity(eq) : "—")
                        .equipmentType(eq != null ? equipTypeName(eq) : "—")
                        .woNumber(woNumber)
                        .clientName(clientName)
                        .status(log.getStatus() != null ? log.getStatus().name() : null)
                        .startHourMeter(log.getStartHourMeter())
                        .endHourMeter(log.getEndHourMeter())
                        .hoursWorked(log.getHoursWorked())
                        .workingHours(log.getWorkingHours())
                        .idleHours(log.getIdleHours())
                        .standbyHours(log.getStandbyHours())
                        .breakdownHours(log.getBreakdownHours())
                        .fuelConsumed(log.getFuelConsumed())
                        .idleReason(log.getIdleReason())
                        .build());
            }
        }
        rows.sort(Comparator.comparing(DailyMachineRegisterRow::getLogDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(DailyMachineRegisterRow::getMachine, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        return rows;
    }

    // ── 7. Attendance Daily Register ──────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<AttendanceDailyRow> getAttendanceDaily(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Attendance> records = attendanceRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        Map<Long, List<VehicleStaffAssignment>> userAssignments = buildUserAssignmentMap(tenantId, startDate, endDate);
        List<StaffVehicleDayResolver.LeaseSpan> leaseDriverSpans = buildLeaseDriverSpans(tenantId, startDate, endDate);
        List<StaffVehicleDayResolver.LeaseSpan> leaseCleanerSpans = buildLeaseCleanerSpans(tenantId, startDate, endDate);
        // Every user who holds a lease anywhere in the period (span-based, so shared-vehicle drivers
        // are all included — the old collapsed map dropped all but each vehicle's last holder).
        java.util.Set<Long> leaseUserIds = java.util.stream.Stream
                .concat(leaseDriverSpans.stream(), leaseCleanerSpans.stream())
                .map(StaffVehicleDayResolver.LeaseSpan::userId)
                .collect(Collectors.toSet());
        Map<Long, Long> leaseHolderByVehicle = buildLeaseHolderByVehicle(tenantId, startDate, endDate);
        Map<Long, Long> leaseCleanerHolderByVehicle = buildLeaseCleanerHolderByVehicle(tenantId, startDate, endDate);
        com.feros.api.service.LeaseShiftPayResolver.Context shiftCtx = leaseShiftPayResolver.buildContext(tenantId, startDate, endDate);

        // Per-(user, date) shift label for the register, from non-closed shift leases.
        Map<String, String> shiftLabelByUserDate = new HashMap<>();
        leaseShiftAssignmentRepository.findOverlappingByTenantId(tenantId, startDate, endDate).stream()
                .filter(sa -> sa.getLeaseVehicleAssignment().getLease().getStatus() != com.feros.api.enums.LeaseStatus.CLOSED)
                .forEach(sa -> {
                    var s = sa.getLeaseShift();
                    String label = "Shift " + s.getShiftNumber()
                            + " (" + String.format("%02d:%02d", s.getStartTime().getHour(), s.getStartTime().getMinute())
                            + "–" + String.format("%02d:%02d", s.getEndTime().getHour(), s.getEndTime().getMinute()) + ")";
                    java.util.function.BiConsumer<com.feros.api.entity.StaffProfile, java.time.LocalDate> add = (sp, d) -> {
                        if (sp != null && sp.getUser() != null)
                            shiftLabelByUserDate.merge(sp.getUser().getId() + ":" + d, label, (o, n) -> o + ", " + n);
                    };
                    add.accept(sa.getDriverStaff(), sa.getWorkDate());
                    add.accept(sa.getCleanerStaff(), sa.getWorkDate());
                });

        // Per-(user, date) equipment + machine-shift label for operators/cleaners on equipment.
        Map<String, String[]> equipByUserDate = buildEquipmentByUserDate(tenantId, startDate, endDate);

        return records.stream().map(a -> {
            Double hoursWorked = null;
            if (a.getMarkedAt() != null && a.getMarkedOutAt() != null) {
                long minutes = Duration.between(a.getMarkedAt(), a.getMarkedOutAt()).toMinutes();
                hoursWorked = Math.round(minutes / 60.0 * 100.0) / 100.0;
            }
            String shiftLabel = shiftLabelByUserDate.get(a.getUser().getId() + ":" + a.getAttendanceDate());
            String[] equip = equipByUserDate.get(a.getUser().getId() + ":" + a.getAttendanceDate());
            boolean onLease = shiftLabel != null || leaseUserIds.contains(a.getUser().getId());
            return AttendanceDailyRow.builder()
                    .employeeId(a.getUser().getId())
                    .employeeName(a.getUser().getName())
                    .role(primaryRole(a.getUser()))
                    .vehicleRegistrationNumber(resolveVehicleForDate(userAssignments, leaseDriverSpans, leaseCleanerSpans, leaseHolderByVehicle, leaseCleanerHolderByVehicle, shiftCtx, a.getUser().getId(), tenantId, a.getAttendanceDate()))
                    .equipmentRegistrationNumber(equip != null ? equip[0] : null)
                    .isLease(onLease)
                    .shiftLabel(shiftLabel != null ? shiftLabel : (equip != null ? equip[1] : null))
                    .attendanceDate(a.getAttendanceDate())
                    .attendanceType(a.getAttendanceType().getName())
                    .markedAt(a.getMarkedAt())
                    .markedOutAt(a.getMarkedOutAt())
                    .hoursWorked(hoursWorked)
                    .approvalStatus(a.getApprovalStatus().name())
                    .leaveType(a.getLeaveType() != null ? a.getLeaveType().getName() : null)
                    .remarks(a.getRemarks())
                    .build();
        }).toList();
    }

    /** "userId:date" → [equipmentLabel, machineShiftLabel|null] for operators/cleaners on equipment.
     *  Standing logs win over shift (same precedence as AttendanceServiceImpl.resolveMachineForUser). */
    private Map<String, String[]> buildEquipmentByUserDate(Long tenantId, LocalDate startDate, LocalDate endDate) {
        Map<String, String[]> m = new HashMap<>();
        // Machine-shift crew — single workDate, carries a shift label
        for (com.feros.api.entity.MachineShiftAssignment a : machineShiftAssignmentRepository
                .findOverlappingByTenantId(tenantId, startDate, endDate)) {
            var s = a.getWorkOrderShift();
            String label = equipLabel(a.getMachineAssignment().getEquipment());
            String shift = "Shift " + s.getShiftNumber()
                    + " (" + String.format("%02d:%02d", s.getStartTime().getHour(), s.getStartTime().getMinute())
                    + "–" + String.format("%02d:%02d", s.getEndTime().getHour(), s.getEndTime().getMinute()) + ")";
            if (a.getOperatorStaff() != null && a.getOperatorStaff().getUser() != null)
                m.put(a.getOperatorStaff().getUser().getId() + ":" + a.getWorkDate(), new String[]{label, shift});
            if (a.getCleanerStaff() != null && a.getCleanerStaff().getUser() != null)
                m.put(a.getCleanerStaff().getUser().getId() + ":" + a.getWorkDate(), new String[]{label, shift});
        }
        // Standing operators/cleaners — no shift label; overwrite shift (logs win)
        java.time.LocalDateTime from = startDate.atStartOfDay(), to = endDate.atTime(23, 59, 59);
        for (com.feros.api.entity.MachineOperatorAssignmentLog l : machineOperatorLogRepository.findOverlappingByTenantId(tenantId, from, to))
            putStandingEquip(m, l.getOperatorStaff(), l.getMachineAssignment().getEquipment(), l.getAssignedAt(), l.getUnassignedAt(), startDate, endDate);
        for (com.feros.api.entity.MachineCleanerAssignmentLog l : machineCleanerLogRepository.findOverlappingByTenantId(tenantId, from, to))
            putStandingEquip(m, l.getCleanerStaff(), l.getMachineAssignment().getEquipment(), l.getAssignedAt(), l.getUnassignedAt(), startDate, endDate);
        return m;
    }

    private static void putStandingEquip(Map<String, String[]> m, com.feros.api.entity.StaffProfile sp,
            com.feros.api.entity.Equipment eq, java.time.LocalDateTime assignedAt,
            java.time.LocalDateTime unassignedAt, LocalDate startDate, LocalDate endDate) {
        if (sp == null || sp.getUser() == null) return;
        String label = equipLabel(eq);
        LocalDate d = assignedAt.toLocalDate().isAfter(startDate) ? assignedAt.toLocalDate() : startDate;
        LocalDate end = unassignedAt != null && unassignedAt.toLocalDate().isBefore(endDate) ? unassignedAt.toLocalDate() : endDate;
        for (; !d.isAfter(end); d = d.plusDays(1))
            m.put(sp.getUser().getId() + ":" + d, new String[]{label, null});
    }

    private static String equipLabel(com.feros.api.entity.Equipment eq) {
        return eq.getRegistrationNumber() != null ? eq.getRegistrationNumber() : eq.getSerialNumber();
    }

    // ── 8. Attendance Monthly Summary ─────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<AttendanceSummaryRow> getAttendanceSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Attendance> records = attendanceRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        Map<Long, List<VehicleStaffAssignment>> userAssignments = buildUserAssignmentMap(tenantId, startDate, endDate);
        Map<Long, String> leaseMap = buildLeaseDriverMap(tenantId, startDate, endDate);
        Map<Long, List<OrderStaffAllocation>> userOsaMap = orderStaffAllocationRepository
                .findActiveInPeriodForTenant(tenantId, startDate, endDate)
                .stream().collect(Collectors.groupingBy(sa -> sa.getUser().getId()));

        Map<Long, List<Attendance>> byUser = records.stream()
                .collect(Collectors.groupingBy(a -> a.getUser().getId()));

        return byUser.entrySet().stream().map(entry -> {
            List<Attendance> userRecords = entry.getValue();
            Attendance first = userRecords.get(0);

            int present = 0, absent = 0, leave = 0, half = 0, other = 0;
            for (Attendance a : userRecords) {
                String t = a.getAttendanceType().getName().toUpperCase();
                if      (t.contains("PRESENT")) present++;
                else if (t.contains("ABSENT"))  absent++;
                else if (t.contains("LEAVE"))   leave++;
                else if (t.contains("HALF"))    half++;
                else                            other++;
            }

            int total = userRecords.size();
            BigDecimal pct = total > 0
                    ? BigDecimal.valueOf(present * 100.0 / total).setScale(1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            return AttendanceSummaryRow.builder()
                    .employeeId(entry.getKey())
                    .employeeName(first.getUser().getName())
                    .role(primaryRole(first.getUser()))
                    .vehicleRegistrationNumber(resolveVehiclesForPeriod(userAssignments, userOsaMap, leaseMap, entry.getKey()))
                    .presentDays(present)
                    .absentDays(absent)
                    .leaveDays(leave)
                    .halfDays(half)
                    .otherDays(other)
                    .totalRecords(total)
                    .presentPercent(pct)
                    .build();
        }).sorted(Comparator.comparing(AttendanceSummaryRow::getEmployeeName)).toList();
    }

    // ── 9. Attendance Role Summary ────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<AttendanceRoleSummaryRow> getAttendanceRoleSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        // Total active staff per role (source of truth for staffCount)
        Map<String, Long> totalByRole = userRepository.findAllByTenantIdAndIsActiveTrue(tenantId).stream()
                .collect(Collectors.groupingBy(this::primaryRole, Collectors.counting()));

        // Attendance records for the date range — bucket by type + approval status
        List<Attendance> records = attendanceRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);

        Map<String, Set<Long>> pendingByRole      = new HashMap<>();
        Map<String, Set<Long>> presentByRole      = new HashMap<>();
        Map<String, Set<Long>> halfDayByRole      = new HashMap<>();
        Map<String, Set<Long>> leaveByRole        = new HashMap<>();
        Map<String, Set<Long>> holidayByRole      = new HashMap<>();
        Map<String, Set<Long>> weekOffByRole      = new HashMap<>();
        Map<String, Set<Long>> absentByRole       = new HashMap<>();
        Map<String, Set<Long>> anyRecordByRole    = new HashMap<>();

        for (Attendance a : records) {
            String role = primaryRole(a.getUser());
            Long uid = a.getUser().getId();
            String typeName = a.getAttendanceType().getName().toUpperCase();
            anyRecordByRole.computeIfAbsent(role, k -> new HashSet<>()).add(uid);

            if (a.getApprovalStatus() == AttendanceApprovalStatus.PENDING) {
                pendingByRole.computeIfAbsent(role, k -> new HashSet<>()).add(uid);
            } else if (a.getApprovalStatus() == AttendanceApprovalStatus.APPROVED) {
                if      (typeName.contains("PRESENT")) presentByRole.computeIfAbsent(role, k -> new HashSet<>()).add(uid);
                else if (typeName.contains("HALF"))    halfDayByRole.computeIfAbsent(role, k -> new HashSet<>()).add(uid);
                else if (typeName.contains("LEAVE"))   leaveByRole.computeIfAbsent(role, k -> new HashSet<>()).add(uid);
                else if (typeName.contains("HOLIDAY")) holidayByRole.computeIfAbsent(role, k -> new HashSet<>()).add(uid);
                else if (typeName.contains("WEEK") || typeName.contains("OFF")) weekOffByRole.computeIfAbsent(role, k -> new HashSet<>()).add(uid);
                else if (typeName.contains("ABSENT"))  absentByRole.computeIfAbsent(role, k -> new HashSet<>()).add(uid);
            }
        }

        return List.of("DRIVER", "CLEANER", "SUPERVISOR", "OFFICE_STAFF", "SERVICE_MANAGER", "TECHNICIAN", "STORE_KEEPER", "ADMIN")
                .stream()
                .filter(totalByRole::containsKey)
                .map(role -> {
                    int staffCount = totalByRole.get(role).intValue();
                    int hasRecord  = anyRecordByRole.getOrDefault(role, Set.of()).size();
                    return AttendanceRoleSummaryRow.builder()
                            .role(role)
                            .staffCount(staffCount)
                            .pending(pendingByRole.getOrDefault(role, Set.of()).size())
                            .present(presentByRole.getOrDefault(role, Set.of()).size())
                            .halfDay(halfDayByRole.getOrDefault(role, Set.of()).size())
                            .onLeave(leaveByRole.getOrDefault(role, Set.of()).size())
                            .holiday(holidayByRole.getOrDefault(role, Set.of()).size())
                            .weekOff(weekOffByRole.getOrDefault(role, Set.of()).size())
                            .absent(absentByRole.getOrDefault(role, Set.of()).size())
                            .noAttendance(staffCount - hasRecord)
                            .build();
                }).toList();
    }

    // ── 10. LR Register ────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<LrRegisterRow> getLrRegister(LocalDate startDate, LocalDate endDate, Long clientId) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Lr> lrs = clientId != null
                ? lrRepository.findByTenantIdAndDateRangeAndClient(tenantId, startDate, endDate, clientId)
                : lrRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);

        Set<Long> invoicedLrIds = new java.util.HashSet<>(invoiceLrRepository.findActiveLrIds(tenantId));

        return lrs.stream().map(l -> LrRegisterRow.builder()
                .lrId(l.getId())
                .lrNumber(l.getLrNumber())
                .lrDate(l.getLrDate())
                .orderNumber(l.getOrder().getOrderNumber())
                .clientName(l.getOrder().getClient().getClientName())
                .vehicleRegistrationNumber(l.getVehicleAllocation().getVehicle().getRegistrationNumber())
                .driverName(l.getDriver() != null ? l.getDriver().getName() : "—")
                .cleanerName(l.getCleaner() != null ? l.getCleaner().getName() : "—")
                .fromCity(l.getOrder().getSourceCity() != null ? l.getOrder().getSourceCity().getName() : "—")
                .fromState(l.getOrder().getSourceState() != null ? l.getOrder().getSourceState().getName() : "—")
                .toCity(l.getOrder().getDestinationCity() != null ? l.getOrder().getDestinationCity().getName() : "—")
                .toState(l.getOrder().getDestinationState() != null ? l.getOrder().getDestinationState().getName() : "—")
                .materialType(l.getOrder().getMaterialType() != null ? l.getOrder().getMaterialType().getName() : "—")
                .freightRate(l.getOrder().getFreightRate())
                .freightRateType(l.getOrder().getFreightRateType() != null ? l.getOrder().getFreightRateType().name() : "—")
                .allocatedWeight(l.getAllocatedWeight())
                .loadedWeight(l.getLoadedWeight())
                .deliveredWeight(l.getDeliveredWeight())
                .weightVariance(l.getWeightVariance())
                .isOverloaded(l.getIsOverloaded())
                .loadedAt(l.getLoadedAt())
                .deliveredAt(l.getDeliveredAt())
                .ewayBillNumber(l.getEwayBillNumber())
                .ewayBillDate(l.getEwayBillDate())
                .ewayBillValidUpto(l.getEwayBillValidUpto())
                .lrStatus(l.getLrStatus() != null ? l.getLrStatus().name() : "—")
                .remarks(l.getRemarks())
                .isInvoiced(invoicedLrIds.contains(l.getId()))
                .build()).toList();
    }

    // ── 10. Weight Discrepancy ────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<WeightDiscrepancyRow> getWeightDiscrepancy(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return lrRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate).stream()
                .filter(l -> (l.getWeightVariance() != null && l.getWeightVariance().compareTo(BigDecimal.ZERO) != 0)
                        || Boolean.TRUE.equals(l.getIsOverloaded()))
                .map(l -> WeightDiscrepancyRow.builder()
                        .lrId(l.getId())
                        .lrNumber(l.getLrNumber())
                        .lrDate(l.getLrDate())
                        .clientName(l.getOrder().getClient().getClientName())
                        .vehicleRegistrationNumber(l.getVehicleAllocation().getVehicle().getRegistrationNumber())
                        .fromCity(l.getOrder().getSourceCity() != null ? l.getOrder().getSourceCity().getName() : "—")
                        .toCity(l.getOrder().getDestinationCity() != null ? l.getOrder().getDestinationCity().getName() : "—")
                        .materialType(l.getOrder().getMaterialType() != null ? l.getOrder().getMaterialType().getName() : "—")
                        .allocatedWeight(l.getAllocatedWeight())
                        .loadedWeight(l.getLoadedWeight())
                        .deliveredWeight(l.getDeliveredWeight())
                        .weightVariance(l.getWeightVariance())
                        .isOverloaded(l.getIsOverloaded())
                        .lrStatus(l.getLrStatus() != null ? l.getLrStatus().name() : "—")
                        .build())
                .toList();
    }

    // ── 11. Delayed Deliveries ────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<DelayedDeliveryRow> getDelayedDeliveries(LocalDate startDate, LocalDate endDate, int thresholdDays) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDateTime now = LocalDateTime.now();

        return lrRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate).stream()
                .filter(l -> l.getLrStatus() == LrStatus.IN_TRANSIT || l.getLrStatus() == LrStatus.DELIVERED)
                .filter(l -> l.getLoadedAt() != null)
                .filter(l -> {
                    LocalDateTime endTime = l.getDeliveredAt() != null ? l.getDeliveredAt() : now;
                    return java.time.temporal.ChronoUnit.DAYS.between(l.getLoadedAt(), endTime) >= thresholdDays;
                })
                .map(l -> {
                    LocalDateTime endTime = l.getDeliveredAt() != null ? l.getDeliveredAt() : now;
                    long days = java.time.temporal.ChronoUnit.DAYS.between(l.getLoadedAt(), endTime);
                    return buildDelayedRow(l, days);
                })
                .sorted(Comparator.comparingLong(DelayedDeliveryRow::getDaysInTransit).reversed())
                .toList();
    }

    // ── 14. Order Register ────────────────────────────────────────────────────────

    /** orderId → [advance, received(=advance+payment), deductions] from the settlement ledger. */
    private Map<Long, BigDecimal[]> ledgerByOrder(List<Long> orderIds) {
        Map<Long, BigDecimal[]> m = new java.util.HashMap<>();
        if (orderIds.isEmpty()) return m;
        for (com.feros.api.entity.OrderPayment p : orderPaymentRepository.findByOrderIdInAndIsActiveTrue(orderIds)) {
            BigDecimal[] acc = m.computeIfAbsent(p.getOrder().getId(),
                    k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
            BigDecimal amt = p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO;
            switch (p.getType()) {
                case ADVANCE -> { acc[0] = acc[0].add(amt); acc[1] = acc[1].add(amt); }
                case PAYMENT -> acc[1] = acc[1].add(amt);
                case DEDUCTION -> acc[2] = acc[2].add(amt);
            }
        }
        return m;
    }

    /** Collapse [id, count] rows from a grouped COUNT query into an id→count map. */
    private static Map<Long, Long> countMap(List<Object[]> rows) {
        Map<Long, Long> m = new java.util.HashMap<>();
        for (Object[] r : rows) m.put((Long) r[0], ((Number) r[1]).longValue());
        return m;
    }

    /** Balance pending for an order = value − received − deductions. Caller supplies the value basis. */
    private static BigDecimal orderBalance(BigDecimal value, BigDecimal[] ledger) {
        if (ledger == null) return value;
        return value.subtract(ledger[1]).subtract(ledger[2]);
    }

    private static BigDecimal bookedValue(com.feros.api.entity.Order o) {
        return o.getTotalFreightAmount() != null ? o.getTotalFreightAmount() : BigDecimal.ZERO;
    }

    /** DELIVERED LRs in the range — the basis for "actual income" (freight is earned on delivery, not on invoicing). */
    private List<Lr> deliveredLrsInRange(Long tenantId, LocalDate start, LocalDate end) {
        return lrRepository.findByTenantIdAndLrStatusAndDateRange(tenantId, LrStatus.DELIVERED, start, end);
    }

    /** Freight for one LR = Bill-On-aware weight × rate (same source of truth as invoicing). */
    private static BigDecimal lrFreight(Lr lr) {
        return FreightUtil.calculateFreight(lr, lr.getOrder());
    }

    /** Actual income in a range = Σ freight over DELIVERED LRs (earned on delivery). */
    private BigDecimal deliveredRevenue(Long tenantId, LocalDate start, LocalDate end) {
        return deliveredLrsInRange(tenantId, start, end).stream()
                .map(ReportServiceImpl::lrFreight).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal deliveredWeight(Lr lr) {
        BigDecimal w = lr.getDeliveredWeight() != null ? lr.getDeliveredWeight()
                : (lr.getLoadedWeight() != null ? lr.getLoadedWeight() : lr.getAllocatedWeight());
        return w != null ? w : BigDecimal.ZERO;
    }

    private static BigDecimal loadedWeightOf(Lr lr) {
        BigDecimal w = lr.getLoadedWeight() != null ? lr.getLoadedWeight() : lr.getAllocatedWeight();
        return w != null ? w : BigDecimal.ZERO;
    }

    /** Order Register per-order aggregate — see {@link #orderAggByOrder}. */
    private record OrderAgg(BigDecimal deliveredQty, BigDecimal loadedQty, BigDecimal value) {}

    /**
     * Per-order quantities + freight for the Order Register (Bill-On aware):
     *  - deliveredQty = Σ delivered weight over DELIVERED LRs
     *  - loadedQty    = Σ loaded weight over all non-cancelled LRs (loaded at LR creation)
     *  - value (freight): DELIVERED_WEIGHT → freight over DELIVERED LRs; LOADED_WEIGHT → freight over non-cancelled LRs.
     */
    private Map<Long, OrderAgg> orderAggByOrder(List<com.feros.api.entity.Order> orders) {
        List<Long> ids = orders.stream().map(com.feros.api.entity.Order::getId).toList();
        Map<Long, List<Lr>> lrsByOrder = ids.isEmpty() ? Map.of()
                : lrRepository.findByOrderIdInAndIsActiveTrue(ids).stream()
                        .filter(l -> l.getLrStatus() != LrStatus.CANCELLED)
                        .collect(Collectors.groupingBy(l -> l.getOrder().getId()));
        Map<Long, OrderAgg> out = new java.util.HashMap<>();
        for (com.feros.api.entity.Order o : orders) {
            List<Lr> lrs = lrsByOrder.getOrDefault(o.getId(), List.of());
            List<Lr> deliveredLrs = lrs.stream().filter(l -> l.getLrStatus() == LrStatus.DELIVERED).toList();
            BigDecimal deliveredQty = deliveredLrs.stream().map(ReportServiceImpl::deliveredWeight).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal loadedQty = lrs.stream().map(ReportServiceImpl::loadedWeightOf).reduce(BigDecimal.ZERO, BigDecimal::add);
            List<Lr> billLrs = o.getBillingOn() == BillingOn.DELIVERED_WEIGHT ? deliveredLrs : lrs;
            BigDecimal value = billLrs.stream().map(ReportServiceImpl::lrFreight).reduce(BigDecimal.ZERO, BigDecimal::add);
            out.put(o.getId(), new OrderAgg(deliveredQty, loadedQty, value));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderRegisterRow> getOrderRegister(LocalDate startDate, LocalDate endDate, String status) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<com.feros.api.entity.Order> orders = status != null
                ? orderRepository.findByTenantIdAndDateRangeAndStatus(tenantId, startDate, endDate, OrderStatus.valueOf(status))
                : orderRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);

        List<Long> ids = orders.stream().map(com.feros.api.entity.Order::getId).toList();
        Map<Long, BigDecimal[]> ledger = ledgerByOrder(ids);
        Map<Long, OrderAgg> aggByOrder = orderAggByOrder(orders);
        java.util.Set<Long> invoiced = ids.isEmpty()
                ? java.util.Set.of()
                : new java.util.HashSet<>(invoiceLrRepository.findInvoicedOrderIds(ids));

        return orders.stream().map(o -> {
            BigDecimal[] led = ledger.get(o.getId());
            OrderAgg agg = aggByOrder.getOrDefault(o.getId(), new OrderAgg(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
            BigDecimal deliveredQty = agg.deliveredQty();
            BigDecimal value = agg.value();
            return OrderRegisterRow.builder()
                .orderId(o.getId())
                .orderNumber(o.getOrderNumber())
                .orderDate(o.getOrderDate())
                .expectedDeliveryDate(o.getExpectedDeliveryDate())
                .clientName(o.getClient().getClientName())
                .materialType(o.getMaterialType() != null ? o.getMaterialType().getName() : "—")
                .fromCity(o.getSourceCity() != null ? o.getSourceCity().getName() : "—")
                .fromState(o.getSourceState() != null ? o.getSourceState().getName() : "—")
                .toCity(o.getDestinationCity() != null ? o.getDestinationCity().getName() : "—")
                .toState(o.getDestinationState() != null ? o.getDestinationState().getName() : "—")
                .totalWeight(o.getTotalWeight())
                .totalWeightFulfilled(deliveredQty)  // DELIVERED LRs only (excludes in-transit/allocated)
                .loadedWeightQty(agg.loadedQty())    // loaded weight over all non-cancelled LRs
                .billingOn(o.getBillingOn() != null ? o.getBillingOn().name() : BillingOn.LOADED_WEIGHT.name())
                .freightRateType(o.getFreightRateType() != null ? o.getFreightRateType().name() : "—")
                .freightRate(o.getFreightRate())
                .totalFreightAmount(value)  // Bill-On-aware: loaded qty × rate or delivered qty × rate
                .orderStatus(o.getOrderStatus() != null ? o.getOrderStatus().name() : "—")
                .orderPaymentStatus(o.getOrderPaymentStatus() != null ? o.getOrderPaymentStatus().name() : "—")
                .shortfallWeight(o.getShortCloseReason() != null && o.getTotalWeight() != null
                        ? o.getTotalWeight().subtract(deliveredQty)
                        : null)
                .shortCloseReason(o.getShortCloseReason() != null ? o.getShortCloseReason().name() : null)
                .invoiceStatus(invoiced.contains(o.getId()) ? "INVOICED" : "NOT_INVOICED")
                .advanceReceived(led != null ? led[0] : BigDecimal.ZERO)
                .paidAmount(led != null ? led[1].subtract(led[0]) : BigDecimal.ZERO)
                .deductionAmount(led != null ? led[2] : BigDecimal.ZERO)
                .balance(orderBalance(value, led))
                .vehicleCount(orderVehicleAllocationRepository.countByOrderIdAndIsActiveTrue(o.getId()))
                .durationDays(o.getExpectedDeliveryDate() != null
                        ? (int) ChronoUnit.DAYS.between(o.getOrderDate(), o.getExpectedDeliveryDate())
                        : null)
                .build();
        }).toList();
    }

    // ── 15. Open Orders ───────────────────────────────────────────────────────────

    private static final List<OrderStatus> OPEN_STATUSES = List.of(
            OrderStatus.PENDING, OrderStatus.PARTIALLY_ASSIGNED, OrderStatus.FULLY_ASSIGNED,
            OrderStatus.IN_TRANSIT, OrderStatus.PARTIALLY_DELIVERED);

    @Override
    @Transactional(readOnly = true)
    public List<OpenOrderRow> getOpenOrders() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return orderRepository.findByTenantIdAndIsActiveTrue(tenantId).stream()
                .filter(o -> OPEN_STATUSES.contains(o.getOrderStatus()))
                .map(o -> {
                    BigDecimal pending = o.getTotalWeight().subtract(
                            o.getTotalWeightFulfilled() != null ? o.getTotalWeightFulfilled() : BigDecimal.ZERO).max(BigDecimal.ZERO);
                    return OpenOrderRow.builder()
                            .orderId(o.getId())
                            .orderNumber(o.getOrderNumber())
                            .orderDate(o.getOrderDate())
                            .expectedDeliveryDate(o.getExpectedDeliveryDate())
                            .clientName(o.getClient().getClientName())
                            .materialType(o.getMaterialType() != null ? o.getMaterialType().getName() : "—")
                            .fromCity(o.getSourceCity() != null ? o.getSourceCity().getName() : "—")
                            .toCity(o.getDestinationCity() != null ? o.getDestinationCity().getName() : "—")
                            .totalWeight(o.getTotalWeight())
                            .totalWeightFulfilled(o.getTotalWeightFulfilled())
                            .pendingWeight(pending)
                            .orderStatus(o.getOrderStatus() != null ? o.getOrderStatus().name() : "—")
                            .build();
                })
                .sorted(Comparator.comparing(r -> r.getOrderDate() != null ? r.getOrderDate() : java.time.LocalDate.MIN))
                .toList();
    }

    // ── 16. Order Client Summary ──────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<OrderClientSummaryRow> getOrderClientSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<com.feros.api.entity.Order> all = orderRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        Map<Long, List<com.feros.api.entity.Order>> byClient = all.stream()
                .collect(Collectors.groupingBy(o -> o.getClient().getId()));
        List<Long> orderIds = all.stream().map(com.feros.api.entity.Order::getId).toList();
        Map<Long, BigDecimal[]> ledger = ledgerByOrder(orderIds);
        // Per-order LR billing status: an order is "billing completed" when every active LR is invoiced.
        Map<Long, Long> totalLrs = countMap(orderIds.isEmpty() ? List.of() : lrRepository.countActiveByOrderIds(orderIds));
        Map<Long, Long> invoicedLrs = countMap(orderIds.isEmpty() ? List.of() : invoiceLrRepository.countInvoicedLrsByOrderIds(orderIds));

        return byClient.entrySet().stream().map(entry -> {
            List<com.feros.api.entity.Order> orders = entry.getValue();
            com.feros.api.entity.Order first = orders.get(0);
            return OrderClientSummaryRow.builder()
                    .clientId(entry.getKey())
                    .clientName(first.getClient().getClientName())
                    .totalOrders(orders.size())
                    .completedOrders((int) orders.stream().filter(o -> o.getOrderStatus() == OrderStatus.COMPLETED || o.getOrderStatus() == OrderStatus.DELIVERED).count())
                    .inProgressOrders((int) orders.stream().filter(o -> OPEN_STATUSES.contains(o.getOrderStatus())).count())
                    .cancelledOrders((int) orders.stream().filter(o -> o.getOrderStatus() == OrderStatus.CANCELLED).count())
                    .totalWeight(orders.stream().map(com.feros.api.entity.Order::getTotalWeight).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .totalWeightFulfilled(orders.stream().map(com.feros.api.entity.Order::getTotalWeightFulfilled).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .totalFreightAmount(orders.stream().map(com.feros.api.entity.Order::getTotalFreightAmount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .balance(orders.stream()
                            .filter(o -> o.getOrderStatus() != OrderStatus.CANCELLED)
                            .map(o -> orderBalance(bookedValue(o), ledger.get(o.getId())))
                            .reduce(BigDecimal.ZERO, BigDecimal::add))
                    .billingCompletedOrders((int) orders.stream()
                            .filter(o -> totalLrs.getOrDefault(o.getId(), 0L) > 0
                                    && invoicedLrs.getOrDefault(o.getId(), 0L) >= totalLrs.get(o.getId()))
                            .count())
                    .billingPendingOrders((int) orders.stream()
                            .filter(o -> o.getOrderStatus() == OrderStatus.COMPLETED || o.getOrderStatus() == OrderStatus.DELIVERED)
                            .filter(o -> totalLrs.getOrDefault(o.getId(), 0L) > 0
                                    && invoicedLrs.getOrDefault(o.getId(), 0L) < totalLrs.get(o.getId()))
                            .count())
                    .collection(orders.stream()
                            .filter(o -> o.getOrderStatus() != OrderStatus.CANCELLED)
                            .map(o -> ledger.get(o.getId()))
                            .filter(Objects::nonNull)
                            .map(l -> l[1])
                            .reduce(BigDecimal.ZERO, BigDecimal::add))
                    .pendingValue(orders.stream()
                            .filter(o -> o.getOrderStatus() != OrderStatus.CANCELLED)
                            .map(o -> {
                                BigDecimal value = o.getTotalFreightAmount() != null ? o.getTotalFreightAmount() : BigDecimal.ZERO;
                                BigDecimal[] l = ledger.get(o.getId());
                                return l == null ? value : value.subtract(l[1]);
                            })
                            .reduce(BigDecimal.ZERO, BigDecimal::add))
                    .build();
        }).sorted(Comparator.comparing(OrderClientSummaryRow::getClientName)).toList();
    }

    // ── 17. Overdue Orders ────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<OverdueOrderRow> getOverdueOrders(int thresholdDays) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDate today = TimeUtil.today();

        List<com.feros.api.entity.Order> overdue = orderRepository.findByTenantIdAndIsActiveTrue(tenantId).stream()
                .filter(o -> OPEN_STATUSES.contains(o.getOrderStatus()))
                .filter(o -> o.getExpectedDeliveryDate() != null)
                .filter(o -> java.time.temporal.ChronoUnit.DAYS.between(o.getExpectedDeliveryDate(), today) >= thresholdDays)
                .toList();
        Map<Long, BigDecimal[]> ledger = ledgerByOrder(overdue.stream().map(com.feros.api.entity.Order::getId).toList());

        return overdue.stream()
                .map(o -> {
                    long daysOverdue = java.time.temporal.ChronoUnit.DAYS.between(o.getExpectedDeliveryDate(), today);
                    return OverdueOrderRow.builder()
                            .orderId(o.getId())
                            .orderNumber(o.getOrderNumber())
                            .orderDate(o.getOrderDate())
                            .expectedDeliveryDate(o.getExpectedDeliveryDate())
                            .daysOverdue(daysOverdue)
                            .clientName(o.getClient().getClientName())
                            .materialType(o.getMaterialType() != null ? o.getMaterialType().getName() : "—")
                            .fromCity(o.getSourceCity() != null ? o.getSourceCity().getName() : "—")
                            .toCity(o.getDestinationCity() != null ? o.getDestinationCity().getName() : "—")
                            .totalWeight(o.getTotalWeight())
                            .totalWeightFulfilled(o.getTotalWeightFulfilled())
                            .orderStatus(o.getOrderStatus() != null ? o.getOrderStatus().name() : "—")
                            .balance(orderBalance(bookedValue(o), ledger.get(o.getId())))
                            .build();
                })
                .sorted(Comparator.comparingLong(OverdueOrderRow::getDaysOverdue).reversed())
                .toList();
    }

    // ── 18. Weight Fulfillment ────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<WeightFulfillmentRow> getWeightFulfillment(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return orderRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate).stream()
                .filter(o -> o.getOrderStatus() != OrderStatus.CANCELLED)
                .map(o -> {
                    BigDecimal fulfilled = o.getTotalWeightFulfilled() != null ? o.getTotalWeightFulfilled() : BigDecimal.ZERO;
                    // Short-closed orders are complete by agreement — the undelivered balance is not "pending".
                    boolean shortClosed = o.getShortCloseReason() != null;
                    BigDecimal pending = shortClosed ? BigDecimal.ZERO
                            : o.getTotalWeight().subtract(fulfilled).max(BigDecimal.ZERO);
                    BigDecimal pct = shortClosed ? BigDecimal.valueOf(100)
                            : (o.getTotalWeight().compareTo(BigDecimal.ZERO) > 0
                                ? fulfilled.multiply(BigDecimal.valueOf(100)).divide(o.getTotalWeight(), 1, java.math.RoundingMode.HALF_UP)
                                : BigDecimal.ZERO);
                    return WeightFulfillmentRow.builder()
                            .orderId(o.getId())
                            .orderNumber(o.getOrderNumber())
                            .orderDate(o.getOrderDate())
                            .clientName(o.getClient().getClientName())
                            .materialType(o.getMaterialType() != null ? o.getMaterialType().getName() : "—")
                            .fromCity(o.getSourceCity() != null ? o.getSourceCity().getName() : "—")
                            .toCity(o.getDestinationCity() != null ? o.getDestinationCity().getName() : "—")
                            .totalWeight(o.getTotalWeight())
                            .totalWeightFulfilled(fulfilled)
                            .pendingWeight(pending)
                            .fulfillmentPercent(pct)
                            .orderStatus(o.getOrderStatus() != null ? o.getOrderStatus().name() : "—")
                            .build();
                })
                .sorted(Comparator.comparing(WeightFulfillmentRow::getFulfillmentPercent))
                .toList();
    }

    // ── 19. Route-wise Order Summary ──────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<OrderRouteSummaryRow> getOrderRouteSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<com.feros.api.entity.Order> orders = orderRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        Map<String, List<com.feros.api.entity.Order>> byRoute = orders.stream()
                .collect(Collectors.groupingBy(o ->
                        (o.getSourceCity() != null ? o.getSourceCity().getName() : "—") + "|" +
                        (o.getDestinationCity() != null ? o.getDestinationCity().getName() : "—")));

        return byRoute.entrySet().stream().map(entry -> {
            List<com.feros.api.entity.Order> routeOrders = entry.getValue();
            com.feros.api.entity.Order first = routeOrders.get(0);
            return OrderRouteSummaryRow.builder()
                    .fromCity(first.getSourceCity() != null ? first.getSourceCity().getName() : "—")
                    .fromState(first.getSourceState() != null ? first.getSourceState().getName() : "—")
                    .toCity(first.getDestinationCity() != null ? first.getDestinationCity().getName() : "—")
                    .toState(first.getDestinationState() != null ? first.getDestinationState().getName() : "—")
                    .totalOrders(routeOrders.size())
                    .completedOrders((int) routeOrders.stream().filter(o -> o.getOrderStatus() == OrderStatus.COMPLETED || o.getOrderStatus() == OrderStatus.DELIVERED).count())
                    .totalWeight(routeOrders.stream().map(com.feros.api.entity.Order::getTotalWeight).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .totalWeightFulfilled(routeOrders.stream().map(com.feros.api.entity.Order::getTotalWeightFulfilled).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .totalFreightAmount(routeOrders.stream().map(com.feros.api.entity.Order::getTotalFreightAmount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .build();
        }).sorted(Comparator.comparingInt(OrderRouteSummaryRow::getTotalOrders).reversed()).toList();
    }

    // ── 20. Order Payment Status ──────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<OrderPaymentStatusRow> getOrderPaymentStatus(LocalDate startDate, LocalDate endDate, String paymentStatus) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return orderRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate).stream()
                .filter(o -> paymentStatus == null || o.getOrderPaymentStatus() == OrderPaymentStatus.valueOf(paymentStatus))
                .map(o -> OrderPaymentStatusRow.builder()
                        .orderId(o.getId())
                        .orderNumber(o.getOrderNumber())
                        .orderDate(o.getOrderDate())
                        .clientName(o.getClient().getClientName())
                        .totalFreightAmount(o.getTotalFreightAmount())
                        .orderStatus(o.getOrderStatus() != null ? o.getOrderStatus().name() : "—")
                        .orderPaymentStatus(o.getOrderPaymentStatus() != null ? o.getOrderPaymentStatus().name() : "—")
                        .build())
                .sorted(Comparator.comparing(OrderPaymentStatusRow::getClientName))
                .toList();
    }

    // ── 12. Vehicle Trip Summary ──────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<VehicleTripSummaryRow> getVehicleTripSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Lr> lrs = lrRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);

        Map<Long, List<Lr>> byVehicle = lrs.stream()
                .collect(Collectors.groupingBy(l -> l.getVehicleAllocation().getVehicle().getId()));

        return byVehicle.entrySet().stream().map(entry -> {
            List<Lr> vLrs = entry.getValue();
            Lr first = vLrs.get(0);
            Vehicle vehicle = first.getVehicleAllocation().getVehicle();

            return VehicleTripSummaryRow.builder()
                    .vehicleId(vehicle.getId())
                    .registrationNumber(vehicle.getRegistrationNumber())
                    .vehicleType(vehicle.getVehicleType() != null ? vehicle.getVehicleType().getName() : "—")
                    .totalTrips(vLrs.size())
                    .completedTrips((int) vLrs.stream().filter(l -> l.getLrStatus() == LrStatus.DELIVERED).count())
                    .inTransitTrips((int) vLrs.stream().filter(l -> l.getLrStatus() == LrStatus.IN_TRANSIT).count())
                    .cancelledTrips((int) vLrs.stream().filter(l -> l.getLrStatus() == LrStatus.CANCELLED).count())
                    .totalAllocatedWeight(vLrs.stream().map(Lr::getAllocatedWeight).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .totalLoadedWeight(vLrs.stream().map(Lr::getLoadedWeight).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .totalDeliveredWeight(vLrs.stream().map(Lr::getDeliveredWeight).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .build();
        }).sorted(Comparator.comparing(VehicleTripSummaryRow::getRegistrationNumber)).toList();
    }

    // ── 13. Client Trip Summary ───────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<ClientTripSummaryRow> getClientTripSummary(LocalDate startDate, LocalDate endDate, TripScope scope) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Lr> lrs = lrRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);

        if (scope != null) {
            boolean local = scope == TripScope.INTRA_STATE;
            lrs = lrs.stream().filter(l -> isLocalTrip(l) == local).toList();
        }

        Map<Long, List<Lr>> byClient = lrs.stream()
                .collect(Collectors.groupingBy(l -> l.getOrder().getClient().getId()));

        // Invoice counts come from the invoices that actually bill THESE trips' LRs (via invoice_lrs),
        // not from invoices merely dated in the window — an invoice is often raised after the trip, so a
        // date-window match counted 0. Keyed by LR so counts align with the scope-filtered LR set.
        // completed = PAID invoice; pending = any non-paid, non-cancelled invoice (DRAFT/SENT/PART/OVERDUE).
        Map<Long, Invoice> invoiceByLrId = new java.util.HashMap<>();
        for (InvoiceLr il : invoiceLrRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate)) {
            if (il.getInvoice() != null && il.getLr() != null) {
                invoiceByLrId.put(il.getLr().getId(), il.getInvoice());
            }
        }

        return byClient.entrySet().stream().map(entry -> {
            List<Lr> cLrs = entry.getValue();
            Client client = cLrs.get(0).getOrder().getClient();

            // distinct invoices billing this client's LRs in the period → bucket by status
            Map<Long, InvoiceStatus> clientInvoices = new java.util.HashMap<>();
            for (Lr l : cLrs) {
                Invoice inv = invoiceByLrId.get(l.getId());
                if (inv != null) clientInvoices.put(inv.getId(), inv.getInvoiceStatus());
            }
            int completedInv = 0, pendingInv = 0;
            for (InvoiceStatus st : clientInvoices.values()) {
                if (st == InvoiceStatus.PAID) completedInv++;
                else if (st != InvoiceStatus.CANCELLED) pendingInv++;
            }
            int[] invCounts = { completedInv, pendingInv };

            return ClientTripSummaryRow.builder()
                    .clientId(client.getId())
                    .clientName(client.getClientName())
                    .totalTrips(cLrs.size())
                    .completedTrips((int) cLrs.stream().filter(l -> l.getLrStatus() == LrStatus.DELIVERED).count())
                    .inTransitTrips((int) cLrs.stream().filter(l -> l.getLrStatus() == LrStatus.IN_TRANSIT).count())
                    .cancelledTrips((int) cLrs.stream().filter(l -> l.getLrStatus() == LrStatus.CANCELLED).count())
                    .completedInvoiceCount(invCounts[0])
                    .pendingInvoiceCount(invCounts[1])
                    .totalAllocatedWeight(cLrs.stream().map(Lr::getAllocatedWeight).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .totalLoadedWeight(cLrs.stream().map(Lr::getLoadedWeight).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .totalDeliveredWeight(cLrs.stream().map(Lr::getDeliveredWeight).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .build();
        }).sorted(Comparator.comparing(ClientTripSummaryRow::getClientName)).toList();
    }

    // Local (intra-state) when the order's source & destination states are both known and equal; otherwise out-station.
    private boolean isLocalTrip(Lr l) {
        com.feros.api.entity.Order o = l.getOrder();
        return o.getSourceState() != null && o.getDestinationState() != null
                && Objects.equals(o.getSourceState().getId(), o.getDestinationState().getId());
    }

    private DelayedDeliveryRow buildDelayedRow(Lr l, long days) {
        return DelayedDeliveryRow.builder()
                .lrId(l.getId())
                .lrNumber(l.getLrNumber())
                .lrDate(l.getLrDate())
                .clientName(l.getOrder().getClient().getClientName())
                .vehicleRegistrationNumber(l.getVehicleAllocation().getVehicle().getRegistrationNumber())
                .driverName(l.getDriver() != null ? l.getDriver().getName() : "—")
                .fromCity(l.getOrder().getSourceCity() != null ? l.getOrder().getSourceCity().getName() : "—")
                .toCity(l.getOrder().getDestinationCity() != null ? l.getOrder().getDestinationCity().getName() : "—")
                .materialType(l.getOrder().getMaterialType() != null ? l.getOrder().getMaterialType().getName() : "—")
                .loadedAt(l.getLoadedAt())
                .daysInTransit(days)
                .lrStatus(l.getLrStatus() != null ? l.getLrStatus().name() : "—")
                .build();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────────

    private Map<Long, List<VehicleStaffAssignment>> buildUserAssignmentMap(Long tenantId, LocalDate startDate, LocalDate endDate) {
        return vehicleStaffAssignmentRepository.findOverlappingForTenant(tenantId, startDate, endDate)
                .stream()
                .collect(Collectors.groupingBy(a -> a.getUser().getId()));
    }

    private Map<Long, String> buildLeaseDriverMap(Long tenantId, LocalDate startDate, LocalDate endDate) {
        Map<Long, String> map = leaseDriverAssignmentLogRepository
                .findOverlappingByTenantId(tenantId, startDate.atStartOfDay(), endDate.atTime(23, 59, 59))
                .stream()
                .filter(l -> l.getDriverStaff() != null && l.getDriverStaff().getUser() != null)
                // latest-assigned driver wins each vehicle — suppresses the displaced driver on a same-day swap
                .collect(Collectors.toMap(
                        l -> l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b))
                .values().stream()
                // a driver who moved between vehicles keeps only their latest vehicle
                .collect(Collectors.toMap(
                        l -> l.getDriverStaff().getUser().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b))
                .values().stream()
                .collect(Collectors.toMap(
                        l -> l.getDriverStaff().getUser().getId(),
                        l -> l.getLeaseVehicleAssignment().getVehicle().getRegistrationNumber()));

        // Merge lease cleaners' latest vehicle (userIds never collide with lease drivers) so a
        // pure-lease cleaner resolves to their lease vehicle exactly like a driver does (fallback 2).
        leaseCleanerAssignmentLogRepository
                .findOverlappingByTenantId(tenantId, startDate.atStartOfDay(), endDate.atTime(23, 59, 59))
                .stream()
                .filter(l -> l.getCleanerStaff() != null && l.getCleanerStaff().getUser() != null)
                .collect(Collectors.toMap(
                        l -> l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b))
                .values().stream()
                .collect(Collectors.toMap(
                        l -> l.getCleanerStaff().getUser().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b))
                .values()
                .forEach(l -> map.putIfAbsent(
                        l.getCleanerStaff().getUser().getId(),
                        l.getLeaseVehicleAssignment().getVehicle().getRegistrationNumber()));
        return map;
    }

    // vehicleId → userId of the current lease driver holding that vehicle in the period
    private Map<Long, Long> buildLeaseHolderByVehicle(Long tenantId, LocalDate startDate, LocalDate endDate) {
        return leaseDriverAssignmentLogRepository
                .findOverlappingByTenantId(tenantId, startDate.atStartOfDay(), endDate.atTime(23, 59, 59))
                .stream()
                .filter(l -> l.getDriverStaff() != null && l.getDriverStaff().getUser() != null)
                .collect(Collectors.toMap(
                        l -> l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b))
                .values().stream()
                .collect(Collectors.toMap(
                        l -> l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l -> l.getDriverStaff().getUser().getId()));
    }

    // vehicleId → userId of the current lease CLEANER holding that vehicle in the period
    private Map<Long, Long> buildLeaseCleanerHolderByVehicle(Long tenantId, LocalDate startDate, LocalDate endDate) {
        return leaseCleanerAssignmentLogRepository
                .findOverlappingByTenantId(tenantId, startDate.atStartOfDay(), endDate.atTime(23, 59, 59))
                .stream()
                .filter(l -> l.getCleanerStaff() != null && l.getCleanerStaff().getUser() != null)
                .collect(Collectors.toMap(
                        l -> l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b))
                .values().stream()
                .collect(Collectors.toMap(
                        l -> l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l -> l.getCleanerStaff().getUser().getId()));
    }

    // Every driver lease log flattened to its date window — NOT collapsed, so a vehicle shared by
    // several drivers in the period resolves per day (see leaseHeldVehicle), instead of only to its
    // last holder. Mirrors StaffVehicleDayResolver.buildContext so payslip == attendance.
    private List<StaffVehicleDayResolver.LeaseSpan> buildLeaseDriverSpans(Long tenantId, LocalDate startDate, LocalDate endDate) {
        return leaseDriverAssignmentLogRepository
                .findOverlappingByTenantId(tenantId, startDate.atStartOfDay(), endDate.atTime(23, 59, 59))
                .stream()
                .filter(l -> l.getDriverStaff() != null && l.getDriverStaff().getUser() != null)
                .map(l -> new StaffVehicleDayResolver.LeaseSpan(
                        l.getDriverStaff().getUser().getId(),
                        l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l.getLeaseVehicleAssignment().getVehicle(),
                        l.getAssignedAt().toLocalDate(),
                        l.getUnassignedAt() != null ? l.getUnassignedAt().toLocalDate() : null,
                        l.getAssignedAt()))
                .toList();
    }

    private List<StaffVehicleDayResolver.LeaseSpan> buildLeaseCleanerSpans(Long tenantId, LocalDate startDate, LocalDate endDate) {
        return leaseCleanerAssignmentLogRepository
                .findOverlappingByTenantId(tenantId, startDate.atStartOfDay(), endDate.atTime(23, 59, 59))
                .stream()
                .filter(l -> l.getCleanerStaff() != null && l.getCleanerStaff().getUser() != null)
                .map(l -> new StaffVehicleDayResolver.LeaseSpan(
                        l.getCleanerStaff().getUser().getId(),
                        l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l.getLeaseVehicleAssignment().getVehicle(),
                        l.getAssignedAt().toLocalDate(),
                        l.getUnassignedAt() != null ? l.getUnassignedAt().toLocalDate() : null,
                        l.getAssignedAt()))
                .toList();
    }

    /** The lease vehicle this user actually holds on {@code date}: among spans covering the day, the
     *  latest-assigned per vehicle decides the holder (handover day → incoming driver wins); the user
     *  gets their latest-assigned held vehicle. Verbatim mirror of StaffVehicleDayResolver.leaseHeldVehicle. */
    private Vehicle leaseHeldVehicle(List<StaffVehicleDayResolver.LeaseSpan> spans, Long userId, LocalDate date) {
        Map<Long, StaffVehicleDayResolver.LeaseSpan> holderByVehicle = spans.stream()
                .filter(s -> !s.from().isAfter(date) && (s.to() == null || !s.to().isBefore(date)))
                .collect(Collectors.toMap(
                        StaffVehicleDayResolver.LeaseSpan::vehicleId, s -> s,
                        (a, b) -> a.assignedAt().isAfter(b.assignedAt()) ? a : b));
        return holderByVehicle.values().stream()
                .filter(s -> s.userId().equals(userId))
                .max(Comparator.comparing(StaffVehicleDayResolver.LeaseSpan::assignedAt))
                .map(StaffVehicleDayResolver.LeaseSpan::vehicle)
                .orElse(null);
    }

    /** The user holding {@code vehicleId}'s lease slot ON {@code date}, or null when no lease covers it
     *  that day. Date-aware replacement for the pay-cycle-wide leaseHolderByVehicle collapse in the
     *  VSA-displacement check. Verbatim mirror of StaffVehicleDayResolver.leaseHolderOnDate. */
    private Long leaseHolderOnDate(List<StaffVehicleDayResolver.LeaseSpan> spans, Long vehicleId, LocalDate date) {
        return spans.stream()
                // Only an ONGOING lease (extends beyond `date`) displaces a VSA; a lease that ENDED on
                // `date` has handed over, so a VSA assigned the same day is the incoming holder.
                .filter(s -> s.vehicleId().equals(vehicleId)
                        && !s.from().isAfter(date) && (s.to() == null || s.to().isAfter(date)))
                .max(Comparator.comparing(StaffVehicleDayResolver.LeaseSpan::assignedAt))
                .map(StaffVehicleDayResolver.LeaseSpan::userId)
                .orElse(null);
    }

    private String resolveVehicleForDate(Map<Long, List<VehicleStaffAssignment>> userAssignments,
                                         List<StaffVehicleDayResolver.LeaseSpan> leaseDriverSpans,
                                         List<StaffVehicleDayResolver.LeaseSpan> leaseCleanerSpans,
                                         Map<Long, Long> leaseHolderByVehicle,
                                         Map<Long, Long> leaseCleanerHolderByVehicle,
                                         com.feros.api.service.LeaseShiftPayResolver.Context shiftCtx,
                                         Long userId, Long tenantId, LocalDate date) {
        Optional<VehicleStaffAssignment> myVsa = userAssignments.getOrDefault(userId, List.of()).stream()
                .filter(a -> !a.getAssignedFrom().isAfter(date) && (a.getAssignedTo() == null || !a.getAssignedTo().isBefore(date)))
                .max(Comparator.comparing(VehicleStaffAssignment::getAssignedFrom)
                        .thenComparing(VehicleStaffAssignment::getCreatedAt));
        if (myVsa.isPresent()) {
            Long vehicleId = myVsa.get().getVehicle().getId();
            LocalDate myAssignedFrom = myVsa.get().getAssignedFrom();
            String myRole = primaryRole(myVsa.get().getUser());

            // ponytail: suppress swapped-out user — only when same role has a later assignment for same vehicle
            boolean swappedOut = userAssignments.values().stream()
                    .flatMap(List::stream)
                    .anyMatch(a -> !a.getUser().getId().equals(userId)
                            && a.getVehicle().getId().equals(vehicleId)
                            && primaryRole(a.getUser()).equals(myRole)
                            && !a.getAssignedFrom().isAfter(date)
                            && (a.getAssignedTo() == null || !a.getAssignedTo().isBefore(date))
                            && (a.getAssignedFrom().isAfter(myAssignedFrom)
                                // Same start day → the later-created assignment only swaps me out if my
                                // own assignment ENDED on/before this date (a genuine same-day handover).
                                // If mine still covers the day (assignedTo > date, or open), I kept the
                                // vehicle that day, so a later same-day reassignment of this shared
                                // vehicle to someone else must not blank my covered day.
                                || (a.getAssignedFrom().isEqual(myAssignedFrom)
                                    && a.getCreatedAt() != null && myVsa.get().getCreatedAt() != null
                                    && a.getCreatedAt().isAfter(myVsa.get().getCreatedAt())
                                    && myVsa.get().getAssignedTo() != null
                                    && !myVsa.get().getAssignedTo().isAfter(date))));
            // A leased vehicle's DRIVER slot belongs to its lease driver, its CLEANER slot to its
            // lease cleaner — a stale VSA on that slot is displaced (order vehicles have no lease
            // holder, so this is a no-op for them). The two slots are independent: a lease driver
            // never displaces a cleaner's VSA, and vice-versa.
            // Date-aware (see leaseHolderOnDate): the lease holder ON `date`, not the pay-cycle-wide
            // collapse — a vehicle leased only briefly earlier in the window no longer displaces a VSA
            // driver on days no lease covers. Keeps the range register identical to the 1-day screen.
            Long leaseHolder = "CLEANER".equals(myRole)
                    ? leaseHolderOnDate(leaseCleanerSpans, vehicleId, date)
                    : leaseHolderOnDate(leaseDriverSpans, vehicleId, date);
            boolean leaseDisplaced = leaseHolder != null && !leaseHolder.equals(userId)
                    && ("DRIVER".equals(myRole) || "CLEANER".equals(myRole));
            boolean unassignedToday = myVsa.get().getAssignedTo() != null
                    && myVsa.get().getAssignedTo().equals(date)
                    && date.equals(TimeUtil.today());
            // Still the current holder → show it. Otherwise fall through to the driver's real
            // current assignment (active order trip or lease), so a displaced driver shows where
            // they actually are — never the vehicle they were removed from.
            if (!swappedOut && !leaseDisplaced && !unassignedToday) {
                return myVsa.get().getVehicle().getRegistrationNumber();
            }
        }

        // ponytail: fallback 1 — no current standing assignment, but driver is on an active order trip
        String fromOrder = orderStaffAllocationRepository
                .findActiveOnDateForUser(userId, tenantId, date)
                .stream().findFirst()
                .map(sa -> sa.getVehicleAllocation().getVehicle().getRegistrationNumber())
                .orElse(null);
        if (fromOrder != null) return fromOrder;
        // fallback 2 — driver assigned via standing lease log, not VSA. Date-aware: the vehicle this
        // user actually holds on `date` (shared/rotated lease vehicles resolve per day, not collapsed).
        Vehicle leaseVeh = leaseHeldVehicle(leaseDriverSpans, userId, date);
        if (leaseVeh == null) leaseVeh = leaseHeldVehicle(leaseCleanerSpans, userId, date);
        if (leaseVeh != null) return leaseVeh.getRegistrationNumber();
        // fallback 3 — shift-duty lease: date-exact shift assignment (no VSA, no standing log)
        com.feros.api.entity.Vehicle shiftVeh = leaseShiftPayResolver.vehicle(shiftCtx, userId, date);
        return shiftVeh != null ? shiftVeh.getRegistrationNumber() : "—";
    }

    private String resolveVehiclesForPeriod(Map<Long, List<VehicleStaffAssignment>> userAssignments,
                                             Map<Long, List<OrderStaffAllocation>> userOsaMap,
                                             Map<Long, String> leaseMap,
                                             Long userId) {
        LinkedHashSet<String> vehicles = new LinkedHashSet<>();
        userAssignments.getOrDefault(userId, List.of()).stream()
                .map(a -> a.getVehicle().getRegistrationNumber())
                .forEach(vehicles::add);
        userOsaMap.getOrDefault(userId, List.of()).stream()
                .map(sa -> sa.getVehicleAllocation().getVehicle().getRegistrationNumber())
                .forEach(vehicles::add);
        String leaseVehicle = leaseMap.get(userId);
        if (leaseVehicle != null) vehicles.add(leaseVehicle);
        return vehicles.isEmpty() ? "—" : String.join(", ", vehicles);
    }

    // ── Invoice Register ──────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<InvoiceRegisterRow> getInvoiceRegister(LocalDate startDate, LocalDate endDate, String status) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        InvoiceStatus statusEnum = status != null ? InvoiceStatus.valueOf(status) : null;
        return invoiceRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate).stream()
                .filter(i -> statusEnum == null || i.getInvoiceStatus() == statusEnum)
                .map(i -> InvoiceRegisterRow.builder()
                        .invoiceId(i.getId())
                        .invoiceNumber(i.getInvoiceNumber())
                        .invoiceDate(i.getInvoiceDate())
                        .dueDate(i.getDueDate())
                        .clientName(i.getClient().getClientName())
                        .subtotal(i.getSubtotal())
                        .taxAmount(i.getTaxAmount())
                        .totalAmount(i.getTotalAmount())
                        .amountPaid(i.getAmountPaid())
                        .balanceDue(i.getBalanceDue())
                        .invoiceStatus(i.getInvoiceStatus() != null ? i.getInvoiceStatus().name() : "—")
                        .build())
                .toList();
    }

    // ── Outstanding Invoices ──────────────────────────────────────────────────────

    private static final List<InvoiceStatus> OUTSTANDING_STATUSES = List.of(
            InvoiceStatus.SENT, InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.OVERDUE);

    @Override
    @Transactional(readOnly = true)
    public List<OutstandingInvoiceRow> getOutstandingInvoices() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDate today = LocalDate.now();
        return invoiceRepository.findOutstandingInvoices(tenantId).stream()
                .filter(i -> i.getInvoiceStatus() != null && OUTSTANDING_STATUSES.contains(i.getInvoiceStatus()))
                .map(i -> {
                    Long daysOverdue = (i.getDueDate() != null && today.isAfter(i.getDueDate()))
                            ? ChronoUnit.DAYS.between(i.getDueDate(), today) : null;
                    return OutstandingInvoiceRow.builder()
                            .invoiceId(i.getId())
                            .invoiceNumber(i.getInvoiceNumber())
                            .invoiceDate(i.getInvoiceDate())
                            .dueDate(i.getDueDate())
                            .clientName(i.getClient().getClientName())
                            .totalAmount(i.getTotalAmount())
                            .amountPaid(i.getAmountPaid())
                            .balanceDue(i.getBalanceDue())
                            .invoiceStatus(i.getInvoiceStatus().name())
                            .daysOverdue(daysOverdue)
                            .build();
                })
                .sorted(Comparator.comparing(r -> r.getDueDate() != null ? r.getDueDate() : LocalDate.MAX))
                .toList();
    }

    // ── Invoice Aging ─────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<InvoiceAgingRow> getInvoiceAging() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDate today = LocalDate.now();
        return invoiceRepository.findOutstandingInvoices(tenantId).stream()
                .filter(i -> i.getInvoiceStatus() != null && OUTSTANDING_STATUSES.contains(i.getInvoiceStatus()))
                .filter(i -> i.getDueDate() != null && today.isAfter(i.getDueDate()))
                .map(i -> {
                    long days = ChronoUnit.DAYS.between(i.getDueDate(), today);
                    String bucket = days <= 30 ? "1-30 days" : days <= 60 ? "31-60 days" : days <= 90 ? "61-90 days" : "90+ days";
                    return InvoiceAgingRow.builder()
                            .invoiceId(i.getId())
                            .invoiceNumber(i.getInvoiceNumber())
                            .invoiceDate(i.getInvoiceDate())
                            .dueDate(i.getDueDate())
                            .clientName(i.getClient().getClientName())
                            .balanceDue(i.getBalanceDue())
                            .daysOverdue(days)
                            .agingBucket(bucket)
                            .build();
                })
                .sorted(Comparator.comparingLong(InvoiceAgingRow::getDaysOverdue).reversed())
                .toList();
    }

    // ── Collections ───────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<CollectionRow> getCollections(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return invoicePaymentRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate).stream()
                .map(p -> CollectionRow.builder()
                        .paymentId(p.getId())
                        .paymentDate(p.getPaymentDate())
                        .invoiceNumber(p.getInvoice().getInvoiceNumber())
                        .clientName(p.getInvoice().getClient().getClientName())
                        .amount(p.getAmount())
                        .paymentMode(p.getPaymentMode() != null
                                ? (p.getPaymentMode() == com.feros.api.enums.PaymentMode.OTHER && p.getPaymentModeLabel() != null
                                        ? p.getPaymentModeLabel()
                                        : p.getPaymentMode().name())
                                : "—")
                        .referenceNumber(p.getReferenceNumber())
                        .remarks(p.getRemarks())
                        .build())
                .toList();
    }

    // ── Credit Note Register ──────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<CreditNoteRegisterRow> getCreditNoteRegister(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return invoiceCreditNoteRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate).stream()
                .map(cn -> CreditNoteRegisterRow.builder()
                        .creditNoteId(cn.getId())
                        .creditNoteNumber(cn.getCreditNoteNumber())
                        .creditNoteDate(cn.getCreditNoteDate())
                        .clientName(cn.getClient().getClientName())
                        .linkedInvoiceNumber(cn.getInvoice() != null ? cn.getInvoice().getInvoiceNumber() : null)
                        .amount(cn.getAmount())
                        .reason(cn.getReason())
                        .creditNoteStatus(cn.getCreditNoteStatus() != null ? cn.getCreditNoteStatus().name() : "—")
                        .build())
                .toList();
    }

    // ── Trip Expenses ─────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<TripExpenseReportRow> getTripExpenses(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return tripExpenseRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate).stream()
                .map(e -> {
                    Lr lr = e.getLr();
                    BigDecimal itemsTotal = tripExpenseItemRepository.findByTripExpenseIdAndIsActiveTrue(e.getId())
                            .stream().map(i -> i.getAmount() != null ? i.getAmount() : BigDecimal.ZERO)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal batta = e.getDriverBatta().add(e.getCleanerBatta()).add(e.getTripMamulu());
                    BigDecimal total = batta.add(itemsTotal);
                    return TripExpenseReportRow.builder()
                            .lrId(lr.getId())
                            .lrNumber(lr.getLrNumber())
                            .lrDate(lr.getLrDate())
                            .vehicleNumber(lr.getVehicleAllocation().getVehicle().getRegistrationNumber())
                            .driverName(lr.getDriver() != null ? lr.getDriver().getName() : "—")
                            .cleanerName(lr.getCleaner() != null ? lr.getCleaner().getName() : "—")
                            .fromCity(lr.getOrder().getSourceCity() != null ? lr.getOrder().getSourceCity().getName() : "—")
                            .toCity(lr.getOrder().getDestinationCity() != null ? lr.getOrder().getDestinationCity().getName() : "—")
                            .advanceAmount(e.getAdvanceAmount())
                            .driverBatta(e.getDriverBatta())
                            .cleanerBatta(e.getCleanerBatta())
                            .tripMamulu(e.getTripMamulu())
                            .itemsTotal(itemsTotal)
                            .totalExpense(total)
                            .settlementAmount(e.getSettlementAmount())
                            .status(e.getStatus() != null ? e.getStatus().name() : "—")
                            .build();
                })
                .toList();
    }

    // ── Fuel Cost Summary ─────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<FuelCostRow> getFuelCostSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<VehicleFuelLog> logs = fuelLogRepository.findByTenantIdAndDateRange(
                tenantId, startDate.atStartOfDay(), endDate.atTime(LocalTime.MAX));

        Map<Long, List<VehicleFuelLog>> byVehicle = logs.stream()
                .collect(Collectors.groupingBy(l -> l.getVehicle().getId()));

        return byVehicle.entrySet().stream().map(entry -> {
            List<VehicleFuelLog> vLogs = entry.getValue();
            Vehicle vehicle = vLogs.get(0).getVehicle();
            BigDecimal totalLitres = vLogs.stream().map(VehicleFuelLog::getLitresFilled).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal totalCost = vLogs.stream().map(VehicleFuelLog::getTotalCost).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return FuelCostRow.builder()
                    .vehicleId(vehicle.getId())
                    .registrationNumber(vehicle.getRegistrationNumber())
                    .vehicleType(vehicle.getVehicleType() != null ? vehicle.getVehicleType().getName() : "—")
                    .totalFills(vLogs.size())
                    .totalLitres(totalLitres)
                    .totalCost(totalCost)
                    .build();
        }).sorted(Comparator.comparing(FuelCostRow::getRegistrationNumber)).toList();
    }

    // ── Maintenance Cost Summary ──────────────────────────────────────────────────

    // Parts cost per service id = sum of inventory transaction costs for parts linked to each service.
    // Bulk-fetched to avoid N+1. Shared by the per-service and cost-summary maintenance reports.
    private Map<Long, BigDecimal> partsCostByService(List<VehicleService> services) {
        List<Long> serviceIds = services.stream().map(VehicleService::getId).toList();
        if (serviceIds.isEmpty()) return Map.of();

        List<ServicePart> allParts = servicePartRepository.findByServiceIdIn(serviceIds);
        List<Long> partIds = allParts.stream().map(ServicePart::getId).toList();
        Map<Long, BigDecimal> txCostByPartId = partIds.isEmpty()
                ? Map.of()
                : sparePartsTransactionRepository.findByServicePart_IdIn(partIds).stream()
                        .filter(tx -> tx.getTotalCost() != null)
                        .collect(Collectors.toMap(
                                tx -> tx.getServicePart().getId(),
                                SparePartsTransaction::getTotalCost,
                                BigDecimal::add));

        return allParts.stream()
                .collect(Collectors.toMap(
                        sp -> sp.getService().getId(),
                        sp -> txCostByPartId.getOrDefault(sp.getId(), BigDecimal.ZERO),
                        BigDecimal::add));
    }

    // "Oil Filter ×2, Brake Pad ×1" per service — qty = approved if set, else requested.
    // ponytail: separate fetch of service_parts (also loaded by partsCostByService); fine at report scale.
    private Map<Long, String> partsListByService(List<VehicleService> services) {
        List<Long> serviceIds = services.stream().map(VehicleService::getId).toList();
        if (serviceIds.isEmpty()) return Map.of();
        return servicePartRepository.findByServiceIdIn(serviceIds).stream()
                .collect(Collectors.groupingBy(
                        sp -> sp.getService().getId(),
                        Collectors.mapping(sp -> {
                            BigDecimal qty = sp.getQuantityApproved() != null
                                    ? sp.getQuantityApproved() : sp.getQuantityRequested();
                            String name = sp.getSparePart() != null ? sp.getSparePart().getName() : "Part";
                            return name + " ×" + (qty != null ? qty.stripTrailingZeros().toPlainString() : "?");
                        }, Collectors.joining(", "))));
    }

    @Override
    @Transactional(readOnly = true)
    public List<MaintenanceCostRow> getMaintenanceCostSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<VehicleService> services = vehicleServiceRepository
                .findForMaintenanceCostReport(tenantId, startDate, endDate);

        Map<Long, BigDecimal> partsCostByServiceId = partsCostByService(services);

        Map<Long, List<VehicleService>> byVehicle = services.stream()
                .collect(Collectors.groupingBy(s -> s.getVehicle().getId()));

        return byVehicle.entrySet().stream().map(entry -> {
            List<VehicleService> vServices = entry.getValue();
            Vehicle vehicle = vServices.get(0).getVehicle();

            BigDecimal serviceCost = vServices.stream().map(VehicleService::getTotalCost).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal sparePartsCost = vServices.stream()
                    .map(vs -> partsCostByServiceId.getOrDefault(vs.getId(), BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            return MaintenanceCostRow.builder()
                    .vehicleId(vehicle.getId())
                    .registrationNumber(vehicle.getRegistrationNumber())
                    .vehicleType(vehicle.getVehicleType() != null ? vehicle.getVehicleType().getName() : "—")
                    .totalServices(vServices.size())
                    .serviceCost(serviceCost)
                    .sparePartsCost(sparePartsCost)
                    .totalCost(serviceCost.add(sparePartsCost))
                    .build();
        }).sorted(Comparator.comparing(MaintenanceCostRow::getRegistrationNumber)).toList();
    }

    // ── Tyre Cost Summary ─────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<TyreCostRow> getTyreCostSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        List<com.feros.api.entity.Tyre> tyres =
                tyreRepository.findByTenantIdAndPurchaseDateBetweenAndIsActiveTrue(tenantId, startDate, endDate);

        if (tyres.isEmpty()) return List.of();

        // For each tyre, find its first fitting to attribute the cost to a vehicle
        List<Long> tyreIds = tyres.stream().map(com.feros.api.entity.Tyre::getId).toList();
        List<VehicleTyreFitting> fittings =
                vehicleTyreFittingRepository.findByTyreIdInAndIsActiveTrueOrderByFittedDateAscIdAsc(tyreIds);

        // Keep only the FIRST fitting per tyre (earliest fittedDate)
        Map<Long, VehicleTyreFitting> firstFittingByTyreId = new LinkedHashMap<>();
        for (VehicleTyreFitting f : fittings) {
            firstFittingByTyreId.putIfAbsent(f.getTyre().getId(), f);
        }

        // Group tyres by vehicle registration (null vehicle = "Unassigned / In Stock")
        Map<String, List<com.feros.api.entity.Tyre>> byVehicleKey = new LinkedHashMap<>();
        Map<String, VehicleTyreFitting> fittingByKey = new LinkedHashMap<>();

        for (com.feros.api.entity.Tyre t : tyres) {
            VehicleTyreFitting fitting = firstFittingByTyreId.get(t.getId());
            String key = fitting != null ? fitting.getVehicle().getRegistrationNumber() : "UNASSIGNED";
            byVehicleKey.computeIfAbsent(key, k -> new ArrayList<>()).add(t);
            if (fitting != null) fittingByKey.putIfAbsent(key, fitting);
        }

        return byVehicleKey.entrySet().stream().map(entry -> {
            String key = entry.getKey();
            List<com.feros.api.entity.Tyre> vTyres = entry.getValue();
            VehicleTyreFitting fitting = fittingByKey.get(key);

            BigDecimal purchaseCost = vTyres.stream()
                    .map(t -> t.getPurchaseCost() != null ? t.getPurchaseCost() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal retreadingCost = vTyres.stream()
                    .map(t -> t.getTotalRetreadingCost() != null ? t.getTotalRetreadingCost() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            Vehicle vehicle = fitting != null ? fitting.getVehicle() : null;
            return TyreCostRow.builder()
                    .vehicleId(vehicle != null ? vehicle.getId() : null)
                    .registrationNumber(vehicle != null ? vehicle.getRegistrationNumber() : "Unassigned / In Stock")
                    .vehicleType(vehicle != null && vehicle.getVehicleType() != null ? vehicle.getVehicleType().getName() : "—")
                    .tyreCount(vTyres.size())
                    .purchaseCost(purchaseCost)
                    .retreadingCost(retreadingCost)
                    .totalCost(purchaseCost.add(retreadingCost))
                    .build();
        }).sorted(Comparator.comparing(TyreCostRow::getRegistrationNumber)).toList();
    }

    // ── Document Cost Summary ────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<DocumentCostRow> getDocumentCostSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<VehicleDocument> docs = documentRepository.findByTenantIdAndPaidOnBetween(tenantId, startDate, endDate);
        return docs.stream().map(d -> DocumentCostRow.builder()
                .vehicleId(d.getVehicle().getId())
                .registrationNumber(d.getVehicle().getRegistrationNumber())
                .vehicleType(d.getVehicle().getVehicleType() != null ? d.getVehicle().getVehicleType().getName() : "—")
                .documentTypeName(d.getDocumentType().getName())
                .documentNumber(d.getDocumentNumber())
                .issuerName(d.getIssuerName())
                .paidOn(d.getPaidOn())
                .cost(d.getCost())
                .build()
        ).toList();
    }

    // ── Driver Performance ────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<DriverPerformanceRow> getDriverPerformance(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Lr> lrs = lrRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate)
                .stream().filter(l -> l.getDriver() != null).toList();

        List<Attendance> attendance = attendanceRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        Map<Long, List<Attendance>> attendanceByUser = attendance.stream()
                .collect(Collectors.groupingBy(a -> a.getUser().getId()));

        Map<Long, List<Lr>> byDriver = lrs.stream()
                .collect(Collectors.groupingBy(l -> l.getDriver().getId()));

        return byDriver.entrySet().stream().map(entry -> {
            List<Lr> driverLrs = entry.getValue();
            User driver = driverLrs.get(0).getDriver();

            BigDecimal totalWeight = driverLrs.stream()
                    .map(Lr::getLoadedWeight).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            List<Lr> delivered = driverLrs.stream()
                    .filter(l -> l.getDeliveredAt() != null).toList();
            long onTime = delivered.stream().filter(l -> {
                LocalDate expected = l.getOrder().getExpectedDeliveryDate();
                return expected != null && !l.getDeliveredAt().toLocalDate().isAfter(expected);
            }).count();

            List<Attendance> driverAtt = attendanceByUser.getOrDefault(driver.getId(), List.of());
            int present = (int) driverAtt.stream()
                    .filter(a -> a.getAttendanceType().getName().toUpperCase().contains("PRESENT")).count();
            int total = driverAtt.size();
            BigDecimal attPct = total > 0
                    ? BigDecimal.valueOf(present * 100.0 / total).setScale(1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            BigDecimal onTimePct = !delivered.isEmpty()
                    ? BigDecimal.valueOf(onTime * 100.0 / delivered.size()).setScale(1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            return DriverPerformanceRow.builder()
                    .driverId(driver.getId())
                    .driverName(driver.getName())
                    .totalTrips(driverLrs.size())
                    .totalWeight(totalWeight)
                    .deliveredTrips(delivered.size())
                    .onTimeDeliveries((int) onTime)
                    .onTimePct(onTimePct)
                    .presentDays(present)
                    .totalAttendanceDays(total)
                    .attendancePct(attPct)
                    .build();
        }).sorted(Comparator.comparing(DriverPerformanceRow::getDriverName)).toList();
    }

    // ── Cleaner Performance ───────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<CleanerPerformanceRow> getCleanerPerformance(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Lr> lrs = lrRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate)
                .stream().filter(l -> l.getCleaner() != null).toList();

        List<Attendance> attendance = attendanceRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        Map<Long, List<Attendance>> attendanceByUser = attendance.stream()
                .collect(Collectors.groupingBy(a -> a.getUser().getId()));

        Map<Long, List<Lr>> byCleaner = lrs.stream()
                .collect(Collectors.groupingBy(l -> l.getCleaner().getId()));

        return byCleaner.entrySet().stream().map(entry -> {
            List<Lr> cleanerLrs = entry.getValue();
            User cleaner = cleanerLrs.get(0).getCleaner();

            BigDecimal totalWeight = cleanerLrs.stream()
                    .map(Lr::getLoadedWeight).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            List<Attendance> cleanerAtt = attendanceByUser.getOrDefault(cleaner.getId(), List.of());
            int present = (int) cleanerAtt.stream()
                    .filter(a -> a.getAttendanceType().getName().toUpperCase().contains("PRESENT")).count();
            int total = cleanerAtt.size();
            BigDecimal attPct = total > 0
                    ? BigDecimal.valueOf(present * 100.0 / total).setScale(1, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            return CleanerPerformanceRow.builder()
                    .cleanerId(cleaner.getId())
                    .cleanerName(cleaner.getName())
                    .totalTrips(cleanerLrs.size())
                    .totalWeight(totalWeight)
                    .presentDays(present)
                    .totalAttendanceDays(total)
                    .attendancePct(attPct)
                    .build();
        }).sorted(Comparator.comparing(CleanerPerformanceRow::getCleanerName)).toList();
    }

    // ── Vehicle Salary Expense ────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<VehicleSalaryDayRow> getVehicleSalaryExpense(Long vehicleId, int year, int month) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new FerosException("Vehicle not found", HttpStatus.NOT_FOUND));

        java.time.YearMonth ym = java.time.YearMonth.of(year, month);
        int daysInMonth = ym.lengthOfMonth();
        LocalDate firstDay = ym.atDay(1);
        LocalDate lastDay = ym.atEndOfMonth();

        // Get all staff assigned to this vehicle in the month via VehicleStaffAssignment
        List<VehicleStaffAssignment> assignments = vehicleStaffAssignmentRepository
                .findByVehicleIdAndPeriod(vehicleId, tenantId, firstDay, lastDay);

        if (assignments.isEmpty()) return buildEmptyRows(ym, daysInMonth);

        // Build per-user profile info (daily rate + role name)
        java.util.Map<Long, String> nameByUser = new java.util.HashMap<>();
        java.util.Map<Long, String> roleByUser = new java.util.HashMap<>();
        java.util.Map<Long, java.math.BigDecimal> dailyRateByUser = new java.util.HashMap<>();

        java.util.Set<Long> userIds = assignments.stream().map(a -> a.getUser().getId()).collect(java.util.stream.Collectors.toSet());
        for (Long uid : userIds) {
            Optional<StaffProfile> profileOpt = staffProfileRepository.findByUserIdAndTenantIdAndIsActiveTrue(uid, tenantId);
            if (profileOpt.isEmpty()) continue;
            StaffProfile profile = profileOpt.get();
            String uName = assignments.stream().filter(a -> a.getUser().getId().equals(uid))
                    .findFirst().map(a -> a.getUser().getName()).orElse("—");
            nameByUser.put(uid, uName);
            roleByUser.put(uid, profile.getDesignation() != null ? profile.getDesignation().getName() : "Staff");

            com.feros.api.enums.SalaryType st = profile.getSalaryType() != null
                    ? profile.getSalaryType() : com.feros.api.enums.SalaryType.DAILY;
            java.math.BigDecimal rate;
            if (st == com.feros.api.enums.SalaryType.MONTHLY) {
                java.math.BigDecimal sal = profile.getMonthlySalary() != null ? profile.getMonthlySalary() : java.math.BigDecimal.ZERO;
                rate = sal.divide(new java.math.BigDecimal(daysInMonth), 2, java.math.RoundingMode.HALF_UP);
            } else {
                rate = (profile.getDesignation() != null && profile.getDesignation().getPayPerDay() != null)
                        ? profile.getDesignation().getPayPerDay() : java.math.BigDecimal.ZERO;
            }
            dailyRateByUser.put(uid, rate);
        }

        // Determine driver vs cleaner user IDs from role name (DRIVER / CLEANER)
        // We classify by designation name; fallback: first two distinct users = driver then cleaner
        Long driverUserId = null, cleanerUserId = null;
        for (VehicleStaffAssignment a : assignments) {
            Long uid = a.getUser().getId();
            String role = roleByUser.getOrDefault(uid, "").toLowerCase();
            if (driverUserId == null && (role.contains("driver") || role.contains("drv"))) driverUserId = uid;
            else if (cleanerUserId == null && (role.contains("cleaner") || role.contains("helper"))) cleanerUserId = uid;
        }
        // fallback if designation names don't match keywords
        if (driverUserId == null && !userIds.isEmpty()) driverUserId = userIds.iterator().next();
        if (cleanerUserId == null && userIds.size() > 1) {
            for (Long uid : userIds) { if (!uid.equals(driverUserId)) { cleanerUserId = uid; break; } }
        }

        // Attendance sets per user
        final Long finalDriverId = driverUserId;
        final Long finalCleanerId = cleanerUserId;
        java.util.Set<LocalDate> driverPresent = new java.util.HashSet<>();
        java.util.Set<LocalDate> cleanerPresent = new java.util.HashSet<>();
        if (finalDriverId != null) {
            attendanceRepository.findByUserIdAndTenantIdAndAttendanceDateBetweenAndIsActiveTrue(
                    finalDriverId, tenantId, firstDay, lastDay)
                    .stream().filter(a -> a.getAttendanceType().getName().toLowerCase().contains("present"))
                    .forEach(a -> driverPresent.add(a.getAttendanceDate()));
        }
        if (finalCleanerId != null) {
            attendanceRepository.findByUserIdAndTenantIdAndAttendanceDateBetweenAndIsActiveTrue(
                    finalCleanerId, tenantId, firstDay, lastDay)
                    .stream().filter(a -> a.getAttendanceType().getName().toLowerCase().contains("present"))
                    .forEach(a -> cleanerPresent.add(a.getAttendanceDate()));
        }

        // Extra pay (vehicle-level, per assigned staff per day present)
        java.math.BigDecimal extraPerDay = java.math.BigDecimal.ZERO;
        if (!assignments.isEmpty()) {
            Vehicle v = assignments.get(0).getVehicle();
            if (Boolean.TRUE.equals(v.getExtraPayEnabled()) && v.getExtraPayPerDay() != null)
                extraPerDay = v.getExtraPayPerDay();
        }

        java.math.BigDecimal driverRate  = finalDriverId  != null ? dailyRateByUser.getOrDefault(finalDriverId,  java.math.BigDecimal.ZERO) : java.math.BigDecimal.ZERO;
        java.math.BigDecimal cleanerRate = finalCleanerId != null ? dailyRateByUser.getOrDefault(finalCleanerId, java.math.BigDecimal.ZERO) : java.math.BigDecimal.ZERO;
        String driverName  = finalDriverId  != null ? nameByUser.getOrDefault(finalDriverId,  "—") : null;
        String cleanerName = finalCleanerId != null ? nameByUser.getOrDefault(finalCleanerId, "—") : null;
        String driverRole  = finalDriverId  != null ? roleByUser.getOrDefault(finalDriverId,  "Driver") : null;
        String cleanerRole = finalCleanerId != null ? roleByUser.getOrDefault(finalCleanerId, "Cleaner") : null;

        // Build day rows — check assignment covers that date before counting presence
        List<VehicleSalaryDayRow> rows = new ArrayList<>();
        for (int d = 1; d <= daysInMonth; d++) {
            LocalDate date = ym.atDay(d);

            boolean driverAssigned = finalDriverId != null && assignments.stream()
                    .anyMatch(a -> a.getUser().getId().equals(finalDriverId)
                            && !date.isBefore(a.getAssignedFrom())
                            && (a.getAssignedTo() == null || !date.isAfter(a.getAssignedTo())));
            boolean cleanerAssigned = finalCleanerId != null && assignments.stream()
                    .anyMatch(a -> a.getUser().getId().equals(finalCleanerId)
                            && !date.isBefore(a.getAssignedFrom())
                            && (a.getAssignedTo() == null || !date.isAfter(a.getAssignedTo())));

            boolean dp = driverAssigned && driverPresent.contains(date);
            boolean cp = cleanerAssigned && cleanerPresent.contains(date);

            java.math.BigDecimal dTotal = dp ? driverRate.add(extraPerDay) : null;
            java.math.BigDecimal cTotal = cp ? cleanerRate.add(extraPerDay) : null;
            java.math.BigDecimal dayTotal = (dp || cp)
                    ? (dTotal != null ? dTotal : java.math.BigDecimal.ZERO)
                            .add(cTotal != null ? cTotal : java.math.BigDecimal.ZERO)
                    : null;

            rows.add(VehicleSalaryDayRow.builder()
                    .day(d).date(date)
                    .driverName(dp ? driverName : null).driverRole(dp ? driverRole : null)
                    .driverDailyRate(dp ? driverRate : null).driverExtraPay(dp ? extraPerDay : null).driverTotal(dTotal)
                    .cleanerName(cp ? cleanerName : null).cleanerRole(cp ? cleanerRole : null)
                    .cleanerDailyRate(cp ? cleanerRate : null).cleanerExtraPay(cp ? extraPerDay : null).cleanerTotal(cTotal)
                    .dayTotal(dayTotal)
                    .build());
        }
        return rows;
    }

    private List<VehicleSalaryDayRow> buildEmptyRows(java.time.YearMonth ym, int daysInMonth) {
        List<VehicleSalaryDayRow> rows = new ArrayList<>();
        for (int d = 1; d <= daysInMonth; d++)
            rows.add(VehicleSalaryDayRow.builder().day(d).date(ym.atDay(d)).build());
        return rows;
    }

    // ── P&L Summary ───────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public PnlSummaryRow getPnlSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        // Actual income = delivered freight (earned on delivery), not invoiced amount.
        BigDecimal totalInvoiced = deliveredRevenue(tenantId, startDate, endDate);

        List<InvoiceLr> invoiceLrs = invoiceLrRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate);
        BigDecimal totalCollected = paymentsForInvoiceLrs(tenantId, invoiceLrs).stream()
                .map(p -> p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal balanceDue = totalInvoiced.subtract(totalCollected);

        List<LrTripExpense> expenses = tripExpenseRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate);
        Map<Long, BigDecimal> itemTotalById = buildItemTotalMap(expenses);
        BigDecimal tripExpenses = expenses.stream()
                .map(e -> tripTotal(e, itemTotalById))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = endDate.atTime(LocalTime.MAX);
        BigDecimal fuelExpenses = fuelLogRepository.findByTenantIdAndDateRange(tenantId, start, end)
                .stream().map(l -> l.getTotalCost() != null ? l.getTotalCost() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<VehicleService> summaryMaintServices = vehicleServiceRepository.findForMaintenanceCostReport(tenantId, startDate, endDate);
        List<Long> summaryMaintServiceIds = summaryMaintServices.stream().map(VehicleService::getId).toList();
        List<ServicePart> summaryMaintParts = servicePartRepository.findByServiceIdIn(summaryMaintServiceIds);
        List<Long> summaryMaintPartIds = summaryMaintParts.stream().map(ServicePart::getId).toList();
        Map<Long, BigDecimal> summaryMaintTxCostByPartId = summaryMaintPartIds.isEmpty()
                ? Map.of()
                : sparePartsTransactionRepository.findByServicePart_IdIn(summaryMaintPartIds).stream()
                        .filter(tx -> tx.getTotalCost() != null)
                        .collect(Collectors.toMap(tx -> tx.getServicePart().getId(),
                                SparePartsTransaction::getTotalCost, BigDecimal::add));
        BigDecimal maintenanceExpenses = summaryMaintServices.stream().map(s -> {
            BigDecimal labor = s.getTotalCost() != null ? s.getTotalCost() : BigDecimal.ZERO;
            BigDecimal parts = summaryMaintParts.stream()
                    .filter(sp -> sp.getService().getId().equals(s.getId()))
                    .map(sp -> summaryMaintTxCostByPartId.getOrDefault(sp.getId(), BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return labor.add(parts);
        }).reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal documentExpenses = documentRepository.findByTenantIdAndPaidOnBetween(tenantId, startDate, endDate)
                .stream().map(d -> d.getCost() != null ? d.getCost() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal tyreExpenses = tyreRepository.findByTenantIdAndPurchaseDateBetweenAndIsActiveTrue(tenantId, startDate, endDate)
                .stream().map(t -> t.getPurchaseCost() != null ? t.getPurchaseCost() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalExpenses = tripExpenses.add(fuelExpenses).add(maintenanceExpenses).add(tyreExpenses).add(documentExpenses);

        return PnlSummaryRow.builder()
                .totalInvoiced(totalInvoiced)
                .totalCollected(totalCollected)
                .balanceDue(balanceDue)
                .tripExpenses(tripExpenses)
                .fuelExpenses(fuelExpenses)
                .maintenanceExpenses(maintenanceExpenses)
                .tyreExpenses(tyreExpenses)
                .documentExpenses(documentExpenses)
                .totalExpenses(totalExpenses)
                .grossPnl(totalInvoiced.subtract(tripExpenses))
                .netPnl(totalInvoiced.subtract(totalExpenses))
                .build();
    }

    // ── P&L Per Client ────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<ClientPnlRow> getClientPnl(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        // Revenue = delivered freight (actual income); collected still comes from invoice payments.
        Map<Long, List<Lr>> byClient = deliveredLrsInRange(tenantId, startDate, endDate).stream()
                .collect(Collectors.groupingBy(l -> l.getOrder().getClient().getId()));

        List<LrTripExpense> expenses = tripExpenseRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate);
        Map<Long, BigDecimal> itemTotalById = buildItemTotalMap(expenses);
        Map<Long, BigDecimal> expByClient = expenses.stream()
                .collect(Collectors.groupingBy(
                        e -> e.getLr().getOrder().getClient().getId(),
                        Collectors.reducing(BigDecimal.ZERO, e -> tripTotal(e, itemTotalById), BigDecimal::add)
                ));

        List<InvoiceLr> invoiceLrs = invoiceLrRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate);
        Map<Long, BigDecimal> collectedByClient = paymentsForInvoiceLrs(tenantId, invoiceLrs).stream()
                .collect(Collectors.groupingBy(
                        p -> p.getInvoice().getClient().getId(),
                        Collectors.reducing(BigDecimal.ZERO, p -> p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO, BigDecimal::add)
                ));

        return byClient.entrySet().stream().map(entry -> {
            Long clientId = entry.getKey();
            List<Lr> cLrs = entry.getValue();
            Client client = cLrs.get(0).getOrder().getClient();
            BigDecimal revenue = cLrs.stream().map(ReportServiceImpl::lrFreight)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal collected = collectedByClient.getOrDefault(clientId, BigDecimal.ZERO);
            BigDecimal tripExp = expByClient.getOrDefault(clientId, BigDecimal.ZERO);
            return ClientPnlRow.builder()
                    .clientId(clientId)
                    .clientName(client.getClientName())
                    .totalInvoiced(revenue)
                    .totalCollected(collected)
                    .balanceDue(revenue.subtract(collected))
                    .tripExpenses(tripExp)
                    .netPnl(revenue.subtract(tripExp))
                    .build();
        }).sorted(Comparator.comparing(ClientPnlRow::getClientName)).toList();
    }

    // ── P&L Per Vehicle ───────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<VehiclePnlRow> getVehiclePnl(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        Map<Long, List<Lr>> byVehicle = deliveredLrsInRange(tenantId, startDate, endDate).stream()
                .filter(l -> l.getVehicleAllocation() != null && l.getVehicleAllocation().getVehicle() != null)
                .collect(Collectors.groupingBy(l -> l.getVehicleAllocation().getVehicle().getId()));

        List<LrTripExpense> expenses = tripExpenseRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate);
        Map<Long, BigDecimal> itemTotalById = buildItemTotalMap(expenses);
        Map<Long, BigDecimal> tripExpByVehicle = expenses.stream()
                .filter(e -> e.getLr().getVehicleAllocation() != null && e.getLr().getVehicleAllocation().getVehicle() != null)
                .collect(Collectors.groupingBy(
                        e -> e.getLr().getVehicleAllocation().getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO, e -> tripTotal(e, itemTotalById), BigDecimal::add)
                ));

        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = endDate.atTime(LocalTime.MAX);
        Map<Long, BigDecimal> fuelByVehicle = fuelLogRepository.findByTenantIdAndDateRange(tenantId, start, end).stream()
                .collect(Collectors.groupingBy(l -> l.getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO, l -> l.getTotalCost() != null ? l.getTotalCost() : BigDecimal.ZERO, BigDecimal::add)));

        List<VehicleService> maintServices = vehicleServiceRepository.findForMaintenanceCostReport(tenantId, startDate, endDate);
        List<Long> maintServiceIds = maintServices.stream().map(VehicleService::getId).toList();
        List<ServicePart> maintParts = servicePartRepository.findByServiceIdIn(maintServiceIds);
        List<Long> maintPartIds = maintParts.stream().map(ServicePart::getId).toList();
        Map<Long, BigDecimal> maintTxCostByPartId = maintPartIds.isEmpty()
                ? Map.of()
                : sparePartsTransactionRepository.findByServicePart_IdIn(maintPartIds).stream()
                        .filter(tx -> tx.getTotalCost() != null)
                        .collect(Collectors.toMap(tx -> tx.getServicePart().getId(),
                                SparePartsTransaction::getTotalCost, BigDecimal::add));
        Map<Long, BigDecimal> maintPartsCostByServiceId = maintParts.stream()
                .collect(Collectors.toMap(sp -> sp.getService().getId(),
                        sp -> maintTxCostByPartId.getOrDefault(sp.getId(), BigDecimal.ZERO), BigDecimal::add));
        Map<Long, BigDecimal> maintByVehicle = maintServices.stream()
                .collect(Collectors.groupingBy(s -> s.getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO, s -> {
                            BigDecimal labor = s.getTotalCost() != null ? s.getTotalCost() : BigDecimal.ZERO;
                            BigDecimal parts = maintPartsCostByServiceId.getOrDefault(s.getId(), BigDecimal.ZERO);
                            return labor.add(parts);
                        }, BigDecimal::add)));

        Map<Long, BigDecimal> docByVehicle = documentRepository.findByTenantIdAndPaidOnBetween(tenantId, startDate, endDate).stream()
                .collect(Collectors.groupingBy(d -> d.getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO, d -> d.getCost() != null ? d.getCost() : BigDecimal.ZERO, BigDecimal::add)));

        List<com.feros.api.entity.Tyre> pnlTyres = tyreRepository.findByTenantIdAndPurchaseDateBetweenAndIsActiveTrue(tenantId, startDate, endDate);
        Map<Long, BigDecimal> tyreCostByVehicle = new java.util.HashMap<>();
        if (!pnlTyres.isEmpty()) {
            List<Long> pnlTyreIds = pnlTyres.stream().map(com.feros.api.entity.Tyre::getId).toList();
            List<VehicleTyreFitting> pnlFittings = vehicleTyreFittingRepository
                    .findByTyreIdInAndIsActiveTrueOrderByFittedDateAscIdAsc(pnlTyreIds);
            Map<Long, VehicleTyreFitting> firstFittingByTyreId = new LinkedHashMap<>();
            for (VehicleTyreFitting f : pnlFittings) firstFittingByTyreId.putIfAbsent(f.getTyre().getId(), f);
            for (com.feros.api.entity.Tyre t : pnlTyres) {
                VehicleTyreFitting fitting = firstFittingByTyreId.get(t.getId());
                if (fitting != null) {
                    Long vid = fitting.getVehicle().getId();
                    BigDecimal cost = t.getPurchaseCost() != null ? t.getPurchaseCost() : BigDecimal.ZERO;
                    tyreCostByVehicle.merge(vid, cost, BigDecimal::add);
                }
            }
        }

        return byVehicle.entrySet().stream().map(entry -> {
            Long vehicleId = entry.getKey();
            List<Lr> vLrs = entry.getValue();
            Vehicle vehicle = vLrs.get(0).getVehicleAllocation().getVehicle();
            BigDecimal revenue = vLrs.stream().map(ReportServiceImpl::lrFreight)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal tripExp = tripExpByVehicle.getOrDefault(vehicleId, BigDecimal.ZERO);
            BigDecimal fuel = fuelByVehicle.getOrDefault(vehicleId, BigDecimal.ZERO);
            BigDecimal maint = maintByVehicle.getOrDefault(vehicleId, BigDecimal.ZERO);
            BigDecimal tyre = tyreCostByVehicle.getOrDefault(vehicleId, BigDecimal.ZERO);
            BigDecimal doc = docByVehicle.getOrDefault(vehicleId, BigDecimal.ZERO);
            BigDecimal totalExp = tripExp.add(fuel).add(maint).add(tyre).add(doc);
            return VehiclePnlRow.builder()
                    .vehicleId(vehicleId)
                    .registrationNumber(vehicle.getRegistrationNumber())
                    .vehicleType(vehicle.getVehicleType() != null ? vehicle.getVehicleType().getName() : "—")
                    .revenue(revenue)
                    .tripExpenses(tripExp)
                    .fuelCost(fuel)
                    .maintenanceCost(maint)
                    .tyreCost(tyre)
                    .documentCost(doc)
                    .totalExpenses(totalExp)
                    .netPnl(revenue.subtract(totalExp))
                    .build();
        }).sorted(Comparator.comparing(VehiclePnlRow::getRegistrationNumber)).toList();
    }

    // ── P&L Per Route ─────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<RoutePnlRow> getRoutePnl(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        Map<String, List<Lr>> byRoute = deliveredLrsInRange(tenantId, startDate, endDate).stream()
                .filter(l -> l.getOrder().getSourceCity() != null && l.getOrder().getDestinationCity() != null)
                .collect(Collectors.groupingBy(l ->
                        l.getOrder().getSourceCity().getName() + "||" + l.getOrder().getDestinationCity().getName()));

        List<LrTripExpense> expenses = tripExpenseRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate);
        Map<Long, BigDecimal> itemTotalById = buildItemTotalMap(expenses);
        Map<String, BigDecimal> expByRoute = expenses.stream()
                .filter(e -> e.getLr().getOrder().getSourceCity() != null && e.getLr().getOrder().getDestinationCity() != null)
                .collect(Collectors.groupingBy(
                        e -> e.getLr().getOrder().getSourceCity().getName() + "||" + e.getLr().getOrder().getDestinationCity().getName(),
                        Collectors.reducing(BigDecimal.ZERO, e -> tripTotal(e, itemTotalById), BigDecimal::add)
                ));

        return byRoute.entrySet().stream().map(entry -> {
            String[] parts = entry.getKey().split("\\|\\|", 2);
            String fromCity = parts[0];
            String toCity = parts.length > 1 ? parts[1] : "—";
            List<Lr> routeLrs = entry.getValue();
            BigDecimal revenue = routeLrs.stream().map(ReportServiceImpl::lrFreight)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal tripExp = expByRoute.getOrDefault(entry.getKey(), BigDecimal.ZERO);
            return RoutePnlRow.builder()
                    .fromCity(fromCity)
                    .toCity(toCity)
                    .totalTrips(routeLrs.size())
                    .revenue(revenue)
                    .tripExpenses(tripExp)
                    .netPnl(revenue.subtract(tripExp))
                    .build();
        }).sorted(Comparator.comparing(RoutePnlRow::getFromCity).thenComparing(RoutePnlRow::getToCity)).toList();
    }

    // ── P&L Per Client × Vehicle ──────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<ClientVehiclePnlRow> getClientVehiclePnl(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        record CvKey(Long clientId, Long vehicleId) {}

        Map<CvKey, List<Lr>> grouped = deliveredLrsInRange(tenantId, startDate, endDate).stream()
                .filter(l -> l.getVehicleAllocation() != null && l.getVehicleAllocation().getVehicle() != null)
                .collect(Collectors.groupingBy(l -> new CvKey(
                        l.getOrder().getClient().getId(),
                        l.getVehicleAllocation().getVehicle().getId()
                )));

        List<LrTripExpense> expenses = tripExpenseRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate);
        Map<Long, BigDecimal> itemTotalById = buildItemTotalMap(expenses);
        Map<CvKey, BigDecimal> expGrouped = expenses.stream()
                .filter(e -> e.getLr().getVehicleAllocation() != null && e.getLr().getVehicleAllocation().getVehicle() != null)
                .collect(Collectors.groupingBy(
                        e -> new CvKey(e.getLr().getOrder().getClient().getId(), e.getLr().getVehicleAllocation().getVehicle().getId()),
                        Collectors.reducing(BigDecimal.ZERO, e -> tripTotal(e, itemTotalById), BigDecimal::add)
                ));

        return grouped.entrySet().stream().map(entry -> {
            CvKey key = entry.getKey();
            List<Lr> rows = entry.getValue();
            com.feros.api.entity.Client client = rows.get(0).getOrder().getClient();
            Vehicle vehicle = rows.get(0).getVehicleAllocation().getVehicle();
            BigDecimal revenue = rows.stream().map(ReportServiceImpl::lrFreight)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal tripExp = expGrouped.getOrDefault(key, BigDecimal.ZERO);
            return ClientVehiclePnlRow.builder()
                    .clientId(client.getId())
                    .clientName(client.getClientName())
                    .vehicleId(vehicle.getId())
                    .registrationNumber(vehicle.getRegistrationNumber())
                    .vehicleType(vehicle.getVehicleType() != null ? vehicle.getVehicleType().getName() : "—")
                    .totalTrips(rows.size())
                    .revenue(revenue)
                    .tripExpenses(tripExp)
                    .netPnl(revenue.subtract(tripExp))
                    .build();
        }).sorted(Comparator.comparing(ClientVehiclePnlRow::getClientName)
                .thenComparing(ClientVehiclePnlRow::getRegistrationNumber)).toList();
    }

    // ── P&L Per Trip ──────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<TripPnlRow> getTripPnl(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        List<Lr> lrs = lrRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);

        // Revenue = delivered freight (actual income); undelivered LRs contribute 0.
        Map<Long, BigDecimal> revenueByLr = lrs.stream()
                .filter(l -> l.getLrStatus() == LrStatus.DELIVERED)
                .collect(Collectors.toMap(Lr::getId, ReportServiceImpl::lrFreight, BigDecimal::add));

        // Expenses: map lrId → trip total
        List<LrTripExpense> expenses = tripExpenseRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate);
        Map<Long, BigDecimal> itemTotalById = buildItemTotalMap(expenses);
        Map<Long, BigDecimal> expByLr = expenses.stream()
                .collect(Collectors.toMap(
                        e -> e.getLr().getId(),
                        e -> tripTotal(e, itemTotalById),
                        BigDecimal::add
                ));

        return lrs.stream().map(lr -> {
            BigDecimal revenue = revenueByLr.getOrDefault(lr.getId(), BigDecimal.ZERO);
            BigDecimal tripExp = expByLr.getOrDefault(lr.getId(), BigDecimal.ZERO);
            return TripPnlRow.builder()
                    .lrId(lr.getId())
                    .lrNumber(lr.getLrNumber())
                    .lrDate(lr.getLrDate())
                    .registrationNumber(lr.getVehicleAllocation() != null && lr.getVehicleAllocation().getVehicle() != null
                            ? lr.getVehicleAllocation().getVehicle().getRegistrationNumber() : "—")
                    .clientName(lr.getOrder().getClient().getClientName())
                    .fromCity(lr.getOrder().getSourceCity() != null ? lr.getOrder().getSourceCity().getName() : "—")
                    .toCity(lr.getOrder().getDestinationCity() != null ? lr.getOrder().getDestinationCity().getName() : "—")
                    .revenue(revenue)
                    .tripExpenses(tripExp)
                    .netPnl(revenue.subtract(tripExp))
                    .build();
        }).sorted(Comparator.comparing(TripPnlRow::getLrDate).reversed()).toList();
    }

    // ── Category P&L — rolls the per-vehicle P&L up to (tyre type × body type) ──────
    // Same revenue/expense sources as getVehiclePnl, but: maintenance is split into Spares
    // (parts) vs Service (labour), Salaries is the lease-aware per-vehicle payroll
    // (computeStaffVehicleDayCosts — the SAME truth the payslip/attendance use), and Others
    // folds tyre purchase + document costs. Vehicles with expenses but no revenue still show.
    @Override
    @Transactional(readOnly = true)
    public List<CategoryPnlRow> getCategoryPnl(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        // Revenue by vehicle = delivered freight (actual income), by LR date
        Map<Long, BigDecimal> revenueByVehicle = deliveredLrsInRange(tenantId, startDate, endDate).stream()
                .filter(l -> l.getVehicleAllocation() != null && l.getVehicleAllocation().getVehicle() != null)
                .collect(Collectors.groupingBy(l -> l.getVehicleAllocation().getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO, ReportServiceImpl::lrFreight, BigDecimal::add)));

        // Trip expenses by vehicle
        List<LrTripExpense> expenses = tripExpenseRepository.findByTenantIdAndLrDateRange(tenantId, startDate, endDate);
        Map<Long, BigDecimal> itemTotalById = buildItemTotalMap(expenses);
        Map<Long, BigDecimal> tripExpByVehicle = expenses.stream()
                .filter(e -> e.getLr().getVehicleAllocation() != null && e.getLr().getVehicleAllocation().getVehicle() != null)
                .collect(Collectors.groupingBy(e -> e.getLr().getVehicleAllocation().getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO, e -> tripTotal(e, itemTotalById), BigDecimal::add)));

        // Diesel (fuel) by vehicle
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = endDate.atTime(LocalTime.MAX);
        Map<Long, BigDecimal> fuelByVehicle = fuelLogRepository.findByTenantIdAndDateRange(tenantId, start, end).stream()
                .collect(Collectors.groupingBy(l -> l.getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO, l -> l.getTotalCost() != null ? l.getTotalCost() : BigDecimal.ZERO, BigDecimal::add)));

        // Maintenance split: Spares (parts) vs Service (labour)
        List<VehicleService> maintServices = vehicleServiceRepository.findForMaintenanceCostReport(tenantId, startDate, endDate);
        List<Long> maintServiceIds = maintServices.stream().map(VehicleService::getId).toList();
        List<ServicePart> maintParts = servicePartRepository.findByServiceIdIn(maintServiceIds);
        List<Long> maintPartIds = maintParts.stream().map(ServicePart::getId).toList();
        Map<Long, BigDecimal> maintTxCostByPartId = maintPartIds.isEmpty()
                ? Map.of()
                : sparePartsTransactionRepository.findByServicePart_IdIn(maintPartIds).stream()
                        .filter(tx -> tx.getTotalCost() != null)
                        .collect(Collectors.toMap(tx -> tx.getServicePart().getId(),
                                SparePartsTransaction::getTotalCost, BigDecimal::add));
        Map<Long, BigDecimal> partsCostByServiceId = maintParts.stream()
                .collect(Collectors.toMap(sp -> sp.getService().getId(),
                        sp -> maintTxCostByPartId.getOrDefault(sp.getId(), BigDecimal.ZERO), BigDecimal::add));
        Map<Long, BigDecimal> sparesByVehicle = maintServices.stream()
                .collect(Collectors.groupingBy(s -> s.getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO,
                                s -> partsCostByServiceId.getOrDefault(s.getId(), BigDecimal.ZERO), BigDecimal::add)));
        Map<Long, BigDecimal> serviceByVehicle = maintServices.stream()
                .collect(Collectors.groupingBy(s -> s.getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO,
                                s -> s.getTotalCost() != null ? s.getTotalCost() : BigDecimal.ZERO, BigDecimal::add)));

        // Document cost by vehicle (part of Others)
        Map<Long, BigDecimal> docByVehicle = documentRepository.findByTenantIdAndPaidOnBetween(tenantId, startDate, endDate).stream()
                .collect(Collectors.groupingBy(d -> d.getVehicle().getId(),
                        Collectors.reducing(BigDecimal.ZERO, d -> d.getCost() != null ? d.getCost() : BigDecimal.ZERO, BigDecimal::add)));

        // Tyre purchase cost by vehicle (part of Others) — attributed to the first fitting vehicle
        List<com.feros.api.entity.Tyre> catTyres = tyreRepository.findByTenantIdAndPurchaseDateBetweenAndIsActiveTrue(tenantId, startDate, endDate);
        Map<Long, BigDecimal> tyreCostByVehicle = new java.util.HashMap<>();
        if (!catTyres.isEmpty()) {
            List<Long> catTyreIds = catTyres.stream().map(com.feros.api.entity.Tyre::getId).toList();
            List<VehicleTyreFitting> catFittings = vehicleTyreFittingRepository
                    .findByTyreIdInAndIsActiveTrueOrderByFittedDateAscIdAsc(catTyreIds);
            Map<Long, VehicleTyreFitting> firstFittingByTyreId = new LinkedHashMap<>();
            for (VehicleTyreFitting f : catFittings) firstFittingByTyreId.putIfAbsent(f.getTyre().getId(), f);
            for (com.feros.api.entity.Tyre t : catTyres) {
                VehicleTyreFitting fitting = firstFittingByTyreId.get(t.getId());
                if (fitting != null) {
                    BigDecimal cost = t.getPurchaseCost() != null ? t.getPurchaseCost() : BigDecimal.ZERO;
                    tyreCostByVehicle.merge(fitting.getVehicle().getId(), cost, BigDecimal::add);
                }
            }
        }

        // Salaries by vehicle — lease-aware (VSA → order → lease → shift), same truth as payslip
        Map<Long, BigDecimal> salaryByVehicle = computeStaffVehicleDayCosts(tenantId, "ALL", startDate, endDate).stream()
                .collect(Collectors.groupingBy(StaffVehicleDayCost::vehicleId,
                        Collectors.reducing(BigDecimal.ZERO, StaffVehicleDayCost::dailyPay, BigDecimal::add)));

        // Every active vehicle shows its category, even with zero activity in the range
        Map<Long, Vehicle> vehicleById = vehicleRepository.findByTenantIdAndIsActiveTrue(tenantId).stream()
                .collect(Collectors.toMap(Vehicle::getId, v -> v));
        if (vehicleById.isEmpty()) return List.of();

        class Acc {
            String tyreType; String vehicleType; Integer tyreCount; int count;
            BigDecimal revenue = BigDecimal.ZERO, diesel = BigDecimal.ZERO, salaries = BigDecimal.ZERO,
                    spares = BigDecimal.ZERO, service = BigDecimal.ZERO, tripExp = BigDecimal.ZERO, others = BigDecimal.ZERO;
        }
        Map<String, Acc> byCategory = new LinkedHashMap<>();
        for (Vehicle v : vehicleById.values()) {
            String tyreType = v.getVehicleType() != null ? v.getVehicleType().getName() : "—";
            String vType = v.getVehicleBodyType() != null ? v.getVehicleBodyType().getName() : "—";
            Integer tc = v.getVehicleType() != null ? v.getVehicleType().getTyreCount() : null;
            Acc a = byCategory.computeIfAbsent(tyreType + "||" + vType, k -> {
                Acc x = new Acc(); x.tyreType = tyreType; x.vehicleType = vType; x.tyreCount = tc; return x;
            });
            Long id = v.getId();
            a.count++;
            a.revenue = a.revenue.add(revenueByVehicle.getOrDefault(id, BigDecimal.ZERO));
            a.diesel = a.diesel.add(fuelByVehicle.getOrDefault(id, BigDecimal.ZERO));
            a.salaries = a.salaries.add(salaryByVehicle.getOrDefault(id, BigDecimal.ZERO));
            a.spares = a.spares.add(sparesByVehicle.getOrDefault(id, BigDecimal.ZERO));
            a.service = a.service.add(serviceByVehicle.getOrDefault(id, BigDecimal.ZERO));
            a.tripExp = a.tripExp.add(tripExpByVehicle.getOrDefault(id, BigDecimal.ZERO));
            a.others = a.others.add(tyreCostByVehicle.getOrDefault(id, BigDecimal.ZERO))
                    .add(docByVehicle.getOrDefault(id, BigDecimal.ZERO));
        }

        return byCategory.values().stream().map(a -> {
            BigDecimal totalExp = a.diesel.add(a.salaries).add(a.spares).add(a.service).add(a.tripExp).add(a.others);
            return CategoryPnlRow.builder()
                    .tyreType(a.tyreType)
                    .vehicleType(a.vehicleType)
                    .tyreCount(a.tyreCount)
                    .vehicleCount(a.count)
                    .revenue(a.revenue)
                    .diesel(a.diesel)
                    .salaries(a.salaries)
                    .spares(a.spares)
                    .service(a.service)
                    .tripExpenses(a.tripExp)
                    .others(a.others)
                    .totalExpenses(totalExp)
                    .netPnl(a.revenue.subtract(totalExp))
                    .build();
        }).sorted(Comparator.comparing((CategoryPnlRow r) -> r.getTyreCount(),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(r -> r.getVehicleType() != null ? r.getVehicleType() : "",
                        String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    // ── P&L Helpers ───────────────────────────────────────────────────────────────

    private List<InvoicePayment> paymentsForInvoiceLrs(Long tenantId, List<InvoiceLr> invoiceLrs) {
        if (invoiceLrs.isEmpty()) return List.of();
        Set<Long> invoiceIds = invoiceLrs.stream()
                .map(il -> il.getInvoice().getId())
                .collect(Collectors.toSet());
        return invoicePaymentRepository.findByTenantIdAndInvoiceIds(tenantId, invoiceIds);
    }

    private Map<Long, BigDecimal> buildItemTotalMap(List<LrTripExpense> expenses) {
        if (expenses.isEmpty()) return Map.of();
        List<Long> ids = expenses.stream().map(LrTripExpense::getId).toList();
        return tripExpenseItemRepository.findByTripExpenseIdsAndIsActiveTrue(ids).stream()
                .collect(Collectors.groupingBy(
                        i -> i.getTripExpense().getId(),
                        Collectors.reducing(BigDecimal.ZERO, i -> i.getAmount() != null ? i.getAmount() : BigDecimal.ZERO, BigDecimal::add)
                ));
    }

    private BigDecimal tripTotal(LrTripExpense e, Map<Long, BigDecimal> itemTotalById) {
        BigDecimal batta = e.getDriverBatta().add(e.getCleanerBatta()).add(e.getTripMamulu());
        return batta.add(itemTotalById.getOrDefault(e.getId(), BigDecimal.ZERO));
    }

    private String primaryRole(User user) {
        Set<String> names = user.getRoles().stream()
                .map(r -> r.getName().name())
                .collect(Collectors.toSet());
        for (String r : List.of("DRIVER", "CLEANER", "SUPERVISOR", "OFFICE_STAFF", "SERVICE_MANAGER", "TECHNICIAN", "STORE_KEEPER", "ADMIN")) {
            if (names.contains(r)) return r;
        }
        return names.isEmpty() ? "—" : names.iterator().next();
    }

    // ── Inventory Reports ─────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<StockSummaryRow> getStockSummary() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return sparePartsInventoryRepository.findByTenantIdOrderBySparePartNameAsc(tenantId).stream()
                .map(inv -> {
                    var part = inv.getSparePart();
                    BigDecimal qty = inv.getQuantity() != null ? inv.getQuantity() : BigDecimal.ZERO;
                    int minLevel = part.getMinStockLevel() != null ? part.getMinStockLevel() : 0;
                    String status = qty.signum() == 0 ? "OUT" : (qty.compareTo(BigDecimal.valueOf(minLevel)) <= 0 ? "LOW" : "OK");
                    return StockSummaryRow.builder()
                            .partId(part.getId())
                            .partName(part.getName())
                            .partNumber(part.getPartNumber())
                            .category(part.getCategory())
                            .unit(part.getUnit())
                            .quantityOnHand(qty)
                            .minStockLevel(minLevel)
                            .stockStatus(status)
                            .build();
                }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StockInwardRow> getStockInward(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDateTime from = startDate.atStartOfDay();
        LocalDateTime to = endDate.atTime(LocalTime.MAX);
        return sparePartsTransactionRepository
                .findByTenantIdAndCreatedAtBetweenOrderByCreatedAtDesc(tenantId, from, to).stream()
                .filter(t -> t.getTransactionType() == StockTransactionType.IN)
                .map(t -> {
                    var part = t.getSparePart();
                    return StockInwardRow.builder()
                            .transactionId(t.getId())
                            .transactionDate(t.getCreatedAt())
                            .partName(part.getName())
                            .partNumber(part.getPartNumber())
                            .category(part.getCategory())
                            .unit(part.getUnit())
                            .quantity(t.getQuantity() != null ? t.getQuantity() : BigDecimal.ZERO)
                            .unitCost(t.getUnitCost())
                            .totalCost(t.getTotalCost())
                            .supplierName(t.getSupplierName())
                            .invoiceNo(t.getInvoiceNo())
                            .invoiceDate(t.getInvoiceDate())
                            .referenceType(t.getReferenceType() != null ? t.getReferenceType().name() : "—")
                            .receivedBy(t.getCreatedBy() != null ? t.getCreatedBy().getName() : "—")
                            .notes(t.getNotes())
                            .build();
                }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StockOutwardRow> getStockOutward(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDateTime from = startDate.atStartOfDay();
        LocalDateTime to = endDate.atTime(LocalTime.MAX);
        return sparePartsTransactionRepository
                .findByTenantIdAndCreatedAtBetweenOrderByCreatedAtDesc(tenantId, from, to).stream()
                .filter(t -> t.getTransactionType() == StockTransactionType.OUT
                        || t.getTransactionType() == StockTransactionType.DAMAGE)
                .map(t -> {
                    var part = t.getSparePart();
                    String vehicleReg = null;
                    String requestedBy = null;
                    String approvedBy = null;
                    if (t.getServicePart() != null) {
                        ServicePart sp = t.getServicePart();
                        if (sp.getService() != null && sp.getService().getVehicle() != null) {
                            vehicleReg = sp.getService().getVehicle().getRegistrationNumber();
                        }
                        requestedBy = sp.getRequestedBy() != null ? sp.getRequestedBy().getName() : null;
                        approvedBy = sp.getApprovedBy() != null ? sp.getApprovedBy().getName() : null;
                    }
                    return StockOutwardRow.builder()
                            .transactionId(t.getId())
                            .transactionDate(t.getCreatedAt())
                            .partName(part.getName())
                            .partNumber(part.getPartNumber())
                            .category(part.getCategory())
                            .unit(part.getUnit())
                            .quantity(t.getQuantity() != null ? t.getQuantity() : BigDecimal.ZERO)
                            .totalCost(t.getTotalCost())
                            .transactionType(t.getTransactionType().name())
                            .vehicleRegistration(vehicleReg)
                            .requestedBy(requestedBy)
                            .approvedBy(approvedBy)
                            .notes(t.getNotes())
                            .build();
                }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PartRequestRow> getPartRequests(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return servicePartRepository.findByService_TenantIdAndService_ServiceDateBetween(tenantId, startDate, endDate)
                .stream().map(sp -> {
                    var part = sp.getSparePart();
                    var vehicle = sp.getService() != null ? sp.getService().getVehicle() : null;
                    return PartRequestRow.builder()
                            .servicePartId(sp.getId())
                            .serviceDate(sp.getService() != null ? sp.getService().getServiceDate() : null)
                            .partName(part.getName())
                            .partNumber(part.getPartNumber())
                            .category(part.getCategory())
                            .unit(part.getUnit())
                            .quantityRequested(sp.getQuantityRequested() != null ? sp.getQuantityRequested() : BigDecimal.ZERO)
                            .quantityApproved(sp.getQuantityApproved() != null ? sp.getQuantityApproved() : BigDecimal.ZERO)
                            .vehicleRegistration(vehicle != null ? vehicle.getRegistrationNumber() : null)
                            .vehicleType(vehicle != null && vehicle.getVehicleType() != null ? vehicle.getVehicleType().getName() : null)
                            .requestedBy(sp.getRequestedBy() != null ? sp.getRequestedBy().getName() : null)
                            .approvedBy(sp.getApprovedBy() != null ? sp.getApprovedBy().getName() : null)
                            .approvedAt(sp.getApprovedAt())
                            .status(sp.getStatus() != null ? sp.getStatus().name() : "—")
                            .build();
                }).sorted(Comparator.comparing(PartRequestRow::getServiceDate, Comparator.nullsLast(Comparator.reverseOrder()))).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConsumptionByVehicleRow> getConsumptionByVehicle(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDateTime from = startDate.atStartOfDay();
        LocalDateTime to = endDate.atTime(LocalTime.MAX);
        List<SparePartsTransaction> outward = sparePartsTransactionRepository
                .findByTenantIdAndCreatedAtBetweenOrderByCreatedAtDesc(tenantId, from, to).stream()
                .filter(t -> t.getTransactionType() == StockTransactionType.OUT && t.getServicePart() != null
                        && t.getServicePart().getService() != null && t.getServicePart().getService().getVehicle() != null)
                .toList();

        record VehiclePartKey(Long vehicleId, Long partId) {}

        Map<VehiclePartKey, List<SparePartsTransaction>> byVehiclePart = outward.stream()
                .collect(Collectors.groupingBy(t -> new VehiclePartKey(
                        t.getServicePart().getService().getVehicle().getId(),
                        t.getServicePart().getSparePart().getId())));

        return byVehiclePart.entrySet().stream().map(entry -> {
            List<SparePartsTransaction> txns = entry.getValue();
            Vehicle vehicle = txns.get(0).getServicePart().getService().getVehicle();
            var part = txns.get(0).getServicePart().getSparePart();
            BigDecimal totalCost = txns.stream()
                    .map(t -> t.getTotalCost() != null ? t.getTotalCost() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return ConsumptionByVehicleRow.builder()
                    .vehicleId(vehicle.getId())
                    .registrationNumber(vehicle.getRegistrationNumber())
                    .vehicleType(vehicle.getVehicleType() != null ? vehicle.getVehicleType().getName() : "—")
                    .partId(part.getId())
                    .partName(part.getName())
                    .partCategory(part.getCategory())
                    .timesConsumed(txns.stream().map(t -> t.getQuantity() != null ? t.getQuantity() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .totalCost(totalCost)
                    .build();
        }).sorted(Comparator.comparing(ConsumptionByVehicleRow::getRegistrationNumber)
                .thenComparing(ConsumptionByVehicleRow::getPartName,
                        Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    // ── Tyre Reports ──────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<TyreInventoryRow> getTyreInventory() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Tyre> tyres = tyreRepository.findByTenantIdAndIsActiveTrueOrderByIdDesc(tenantId);

        // Build map of tyre → active fitting (for vehicle + position info)
        Map<Long, VehicleTyreFitting> activeFittings = vehicleTyreFittingRepository
                .findAllActiveFittingsByTenantId(tenantId).stream()
                .collect(Collectors.toMap(f -> f.getTyre().getId(), f -> f, (a, b) -> a));

        return tyres.stream().map(t -> {
            double lifetimeKm = t.getTotalLifetimeKm() != null ? t.getTotalLifetimeKm().doubleValue() : 0;
            double maxKm = t.getMaxLifetimeKm() != null ? t.getMaxLifetimeKm().doubleValue() : 0;
            double pctUsed = maxKm > 0 ? Math.min(100.0, lifetimeKm / maxKm * 100) : 0;

            VehicleTyreFitting fitting = activeFittings.get(t.getId());
            return TyreInventoryRow.builder()
                    .tyreId(t.getId())
                    .serialNumber(t.getSerialNumber())
                    .brand(t.getBrand())
                    .size(t.getSize())
                    .tyreType(t.getTyreType() != null ? t.getTyreType().name() : "—")
                    .plyRating(t.getPlyRating())
                    .purchaseDate(t.getPurchaseDate())
                    .purchaseCost(t.getPurchaseCost())
                    .status(t.getStatus() != null ? t.getStatus().name() : "—")
                    .purchaseCondition(t.getPurchaseCondition() != null ? t.getPurchaseCondition().name() : "NEW")
                    .totalLifetimeKm(lifetimeKm)
                    .maxLifetimeKm(maxKm)
                    .percentLifeUsed(Math.round(pctUsed * 10.0) / 10.0)
                    .retreadCount(t.getRetreadCount() != null ? t.getRetreadCount() : 0)
                    .expiryDate(t.getExpiryDate())
                    .fittedOnVehicle(fitting != null && fitting.getVehicle() != null ? fitting.getVehicle().getRegistrationNumber() : null)
                    .fittedPosition(fitting != null && fitting.getPosition() != null ? fitting.getPosition().getPositionCode() : null)
                    .build();
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TyreFittingRow> getTyreFittingRegister(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return vehicleTyreFittingRepository.findByTenantIdAndFittedDateBetween(tenantId, startDate, endDate)
                .stream().map(f -> TyreFittingRow.builder()
                        .fittingId(f.getId())
                        .fittedDate(f.getFittedDate())
                        .vehicleRegistration(f.getVehicle().getRegistrationNumber())
                        .vehicleType(f.getVehicle().getVehicleType() != null ? f.getVehicle().getVehicleType().getName() : "—")
                        .tyreSerial(f.getTyre().getSerialNumber())
                        .tyreBrand(f.getTyre().getBrand())
                        .tyreSize(f.getTyre().getSize())
                        .tyreType(f.getTyre().getTyreType() != null ? f.getTyre().getTyreType().name() : "—")
                        .position(f.getPosition() != null ? f.getPosition().getPositionCode() : "—")
                        .fittedAtKm(f.getFittedAtKm() != null ? f.getFittedAtKm().doubleValue() : 0)
                        .fittedBy(f.getFittedBy() != null ? f.getFittedBy().getName() : "—")
                        .build())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TyreRemovalRow> getTyreRemovalRegister(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return vehicleTyreFittingRepository.findByTenantIdAndRemovedDateBetween(tenantId, startDate, endDate)
                .stream().map(f -> TyreRemovalRow.builder()
                        .fittingId(f.getId())
                        .removedDate(f.getRemovedDate())
                        .vehicleRegistration(f.getVehicle().getRegistrationNumber())
                        .vehicleType(f.getVehicle().getVehicleType() != null ? f.getVehicle().getVehicleType().getName() : "—")
                        .tyreSerial(f.getTyre().getSerialNumber())
                        .tyreBrand(f.getTyre().getBrand())
                        .tyreSize(f.getTyre().getSize())
                        .position(f.getPosition() != null ? f.getPosition().getPositionCode() : "—")
                        .fittedAtKm(f.getFittedAtKm() != null ? f.getFittedAtKm().doubleValue() : 0)
                        .removedAtKm(f.getRemovedAtKm() != null ? f.getRemovedAtKm().doubleValue() : 0)
                        .kmDriven(f.getKmDriven() != null ? f.getKmDriven().doubleValue() : 0)
                        .removalReason(f.getRemovalReason() != null ? f.getRemovalReason().name() : "—")
                        .removedBy(f.getRemovedBy() != null ? f.getRemovedBy().getName() : "—")
                        .build())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TyreLifeRow> getTyreLifeReport() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        // tyreId -> current (not-removed) fitting, loaded once to avoid N+1
        Map<Long, VehicleTyreFitting> fittingByTyre = vehicleTyreFittingRepository
                .findAllActiveFittingsByTenantId(tenantId).stream()
                .filter(f -> f.getRemovedDate() == null && f.getTyre() != null)
                .collect(Collectors.toMap(f -> f.getTyre().getId(), f -> f, (a, b) -> a));
        return tyreRepository.findByTenantIdAndIsActiveTrueOrderByIdDesc(tenantId).stream()
                .map(t -> {
                    double lifetimeKm = t.getTotalLifetimeKm() != null ? t.getTotalLifetimeKm().doubleValue() : 0;
                    double maxKm = t.getMaxLifetimeKm() != null ? t.getMaxLifetimeKm().doubleValue() : 0;
                    double pctUsed = maxKm > 0 ? Math.min(100.0, lifetimeKm / maxKm * 100) : 0;
                    VehicleTyreFitting fitting = fittingByTyre.get(t.getId());
                    String fittedReg = fitting != null && fitting.getVehicle() != null
                            ? fitting.getVehicle().getRegistrationNumber() : null;
                    String fittedPos = fitting != null && fitting.getPosition() != null
                            ? fitting.getPosition().getPositionCode() : null;
                    return TyreLifeRow.builder()
                            .tyreId(t.getId())
                            .serialNumber(t.getSerialNumber())
                            .brand(t.getBrand())
                            .size(t.getSize())
                            .tyreType(t.getTyreType() != null ? t.getTyreType().name() : "—")
                            .totalLifetimeKm(lifetimeKm)
                            .maxLifetimeKm(maxKm)
                            .percentLifeUsed(Math.round(pctUsed * 10.0) / 10.0)
                            .retreadCount(t.getRetreadCount() != null ? t.getRetreadCount() : 0)
                            .status(t.getStatus() != null ? t.getStatus().name() : "—")
                            .fittedVehicleRegistration(fittedReg)
                            .fittedPosition(fittedPos)
                            .build();
                })
                .sorted(Comparator.comparingDouble(TyreLifeRow::getPercentLifeUsed).reversed())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TyreRequestRow> getTyreRequests(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDateTime from = startDate.atStartOfDay();
        LocalDateTime to = endDate.atTime(LocalTime.MAX);
        return tyreRequestRepository.findByTenantIdAndCreatedAtBetweenAndIsActiveTrueOrderByCreatedAtDesc(tenantId, from, to)
                .stream().map(r -> TyreRequestRow.builder()
                        .requestId(r.getId())
                        .createdAt(r.getCreatedAt())
                        .vehicleRegistration(r.getVehicle().getRegistrationNumber())
                        .vehicleType(r.getVehicle().getVehicleType() != null ? r.getVehicle().getVehicleType().getName() : "—")
                        .position(r.getPosition() != null ? r.getPosition().getPositionCode() : "—")
                        .requestedBy(r.getRequestedBy() != null ? r.getRequestedBy().getName() : "—")
                        .approvedBy(r.getApprovedBy() != null ? r.getApprovedBy().getName() : null)
                        .approvedAt(r.getApprovedAt())
                        .issuedTyreSerial(r.getIssuedTyre() != null ? r.getIssuedTyre().getSerialNumber() : null)
                        .issuedTyreBrand(r.getIssuedTyre() != null ? r.getIssuedTyre().getBrand() : null)
                        .fittedAtKm(r.getFittedAtKm() != null ? r.getFittedAtKm().doubleValue() : 0)
                        .status(r.getStatus() != null ? r.getStatus().name() : "—")
                        .build())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TyreRotationRow> getTyreRotationLog(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<TyreRotationLog> logs = tyreRotationLogRepository.findByTenantIdAndRotationDateBetween(tenantId, startDate, endDate);
        if (logs.isEmpty()) return List.of();

        List<Long> logIds = logs.stream().map(TyreRotationLog::getId).toList();
        Map<Long, List<TyreRotationItem>> itemsByLog = tyreRotationItemRepository
                .findByRotationLogIdInOrderById(logIds).stream()
                .collect(Collectors.groupingBy(i -> i.getRotationLog().getId()));

        return logs.stream().map(log -> {
            List<TyreRotationItem> items = itemsByLog.getOrDefault(log.getId(), List.of());
            List<TyreRotationRow.TyreMovement> movements = items.stream()
                    .map(i -> TyreRotationRow.TyreMovement.builder()
                            .tyreSerial(i.getTyre().getSerialNumber())
                            .tyreBrand(i.getTyre().getBrand())
                            .fromPosition(i.getFromPosition() != null ? i.getFromPosition().getPositionCode() : "—")
                            .toPosition(i.getToPosition() != null ? i.getToPosition().getPositionCode() : "—")
                            .build())
                    .toList();
            return TyreRotationRow.builder()
                    .rotationLogId(log.getId())
                    .rotationDate(log.getRotationDate())
                    .vehicleRegistration(log.getVehicle().getRegistrationNumber())
                    .vehicleType(log.getVehicle().getVehicleType() != null ? log.getVehicle().getVehicleType().getName() : "—")
                    .odometerKm(log.getOdometerKm() != null ? log.getOdometerKm().doubleValue() : 0)
                    .performedBy(log.getPerformedBy() != null ? log.getPerformedBy().getName() : "—")
                    .tyresRotated(items.size())
                    .movements(movements)
                    .build();
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TyreCostPerKmRow> getTyreCostPerKm() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return tyreRepository.findByTenantIdAndIsActiveTrueOrderByIdDesc(tenantId).stream()
                .map(t -> {
                    double purchase  = t.getPurchaseCost() != null ? t.getPurchaseCost().doubleValue() : 0;
                    double retread   = t.getTotalRetreadingCost() != null ? t.getTotalRetreadingCost().doubleValue() : 0;
                    double repair    = t.getTotalRepairCost() != null ? t.getTotalRepairCost().doubleValue() : 0;
                    double lifetime  = t.getTotalLifetimeKm() != null ? t.getTotalLifetimeKm().doubleValue() : 0;
                    double atPurch   = t.getKmAtPurchase() != null ? t.getKmAtPurchase().doubleValue() : 0;
                    double effective = purchase + retread + repair;
                    double billable  = Math.max(0, lifetime - atPurch);
                    Double costPerKm = (billable > 0 && effective > 0)
                            ? Math.round(effective / billable * 100.0) / 100.0 : null;
                    return TyreCostPerKmRow.builder()
                            .tyreId(t.getId())
                            .serialNumber(t.getSerialNumber())
                            .brand(t.getBrand())
                            .size(t.getSize())
                            .tyreType(t.getTyreType() != null ? t.getTyreType().name() : "—")
                            .status(t.getStatus() != null ? t.getStatus().name() : "—")
                            .purchaseCost(purchase)
                            .totalRetreadingCost(retread)
                            .totalRepairCost(repair)
                            .effectiveCost(effective)
                            .billableKm(billable)
                            .costPerKm(costPerKm)
                            .build();
                })
                // Most expensive per km first; tyres with no cost/km yet sink to the bottom
                .sorted(Comparator.comparingDouble((TyreCostPerKmRow r) ->
                        r.getCostPerKm() != null ? r.getCostPerKm() : -1).reversed())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TyreReplacementRow> getTyreReplacementProjection() {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        // Current fitting per tyre → live km using the vehicle's current odometer
        Map<Long, VehicleTyreFitting> activeFittings = vehicleTyreFittingRepository
                .findAllActiveFittingsByTenantId(tenantId).stream()
                .collect(Collectors.toMap(f -> f.getTyre().getId(), f -> f, (a, b) -> a));

        return tyreRepository.findByTenantIdAndStatusAndIsActiveTrueOrderByIdDesc(tenantId, TyreStatus.FITTED).stream()
                .filter(t -> t.getMaxLifetimeKm() != null && t.getMaxLifetimeKm().doubleValue() > 0)
                .map(t -> {
                    VehicleTyreFitting fitting = activeFittings.get(t.getId());
                    double lifetime = t.getTotalLifetimeKm() != null ? t.getTotalLifetimeKm().doubleValue() : 0;
                    // Add in-progress km since the current fitting if the odometer is ahead
                    if (fitting != null && fitting.getVehicle().getCurrentOdometerReading() != null
                            && fitting.getFittedAtKm() != null) {
                        double inProgress = fitting.getVehicle().getCurrentOdometerReading().doubleValue()
                                - fitting.getFittedAtKm().doubleValue();
                        if (inProgress > 0) lifetime += inProgress;
                    }
                    double maxKm = t.getMaxLifetimeKm().doubleValue();
                    double remaining = Math.max(0, maxKm - lifetime);
                    double pctUsed = Math.min(100.0, lifetime / maxKm * 100);
                    String urgency = pctUsed >= 90 ? "HIGH" : pctUsed >= 75 ? "MEDIUM" : "LOW";
                    return TyreReplacementRow.builder()
                            .tyreId(t.getId())
                            .serialNumber(t.getSerialNumber())
                            .brand(t.getBrand())
                            .size(t.getSize())
                            .vehicleRegistration(fitting != null ? fitting.getVehicle().getRegistrationNumber() : "—")
                            .positionCode(fitting != null && fitting.getPosition() != null ? fitting.getPosition().getPositionCode() : "—")
                            .fittedDate(fitting != null ? fitting.getFittedDate() : null)
                            .totalLifetimeKm(Math.round(lifetime * 10.0) / 10.0)
                            .maxLifetimeKm(maxKm)
                            .remainingKm(Math.round(remaining * 10.0) / 10.0)
                            .percentLifeUsed(Math.round(pctUsed * 10.0) / 10.0)
                            .urgency(urgency)
                            .build();
                })
                .sorted(Comparator.comparingDouble(TyreReplacementRow::getPercentLifeUsed).reversed())
                .toList();
    }

    // ── Payroll Reports ────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public VehiclePayrollCostResponse getVehiclePayrollCost(Long vehicleId, String role, LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        String vehicleLabel = "All Vehicles";
        if (vehicleId != null) {
            Vehicle vehicle = vehicleRepository.findById(vehicleId)
                    .orElseThrow(() -> new FerosException("Vehicle not found", HttpStatus.NOT_FOUND));
            vehicleLabel = vehicle.getRegistrationNumber();
        }

        // Lease-aware day-by-day replay (VSA → order → lease → shift), identical resolution to the
        // payslip, so leased-vehicle days now attach to their vehicle instead of being dropped.
        List<StaffVehicleDayCost> costs = computeStaffVehicleDayCosts(tenantId, role, startDate, endDate);

        List<VehiclePayrollCostRow> rows = costs.stream()
                .filter(c -> vehicleId == null || vehicleId.equals(c.vehicleId()))
                .map(c -> VehiclePayrollCostRow.builder()
                        .date(c.date()).vehicleNumber(c.vehicleNumber())
                        .staffName(c.staffName()).role(c.role())
                        .dailyPay(c.dailyPay()).payrollStatus(c.payrollStatus())
                        .build())
                .collect(Collectors.toCollection(ArrayList::new));

        // Client-provided shifts (null staff) cost the tenant nothing, but must still be VISIBLE on
        // the vehicle so "every rupee shows" — emit a ₹0 line for each.
        boolean wantDriver = role == null || role.equalsIgnoreCase("ALL") || role.equalsIgnoreCase("DRIVER");
        boolean wantCleaner = role == null || role.equalsIgnoreCase("ALL") || role.equalsIgnoreCase("CLEANER");
        for (com.feros.api.entity.LeaseShiftAssignment sa :
                leaseShiftAssignmentRepository.findOverlappingByTenantId(tenantId, startDate, endDate)) {
            Vehicle v = sa.getLeaseVehicleAssignment().getVehicle();
            if (vehicleId != null && !v.getId().equals(vehicleId)) continue;
            if (sa.getDriverStaff() == null && wantDriver) {
                rows.add(VehiclePayrollCostRow.builder().date(sa.getWorkDate())
                        .vehicleNumber(v.getRegistrationNumber()).staffName("Client's driver").role("DRIVER")
                        .dailyPay(BigDecimal.ZERO).payrollStatus("—").build());
            }
            if (sa.getCleanerStaff() == null && wantCleaner) {
                rows.add(VehiclePayrollCostRow.builder().date(sa.getWorkDate())
                        .vehicleNumber(v.getRegistrationNumber()).staffName("Client's cleaner").role("CLEANER")
                        .dailyPay(BigDecimal.ZERO).payrollStatus("—").build());
            }
        }

        rows.sort(Comparator.comparing(VehiclePayrollCostRow::getDate)
                .thenComparing(VehiclePayrollCostRow::getVehicleNumber)
                .thenComparing(VehiclePayrollCostRow::getRole));
        BigDecimal grandTotal = rows.stream()
                .map(VehiclePayrollCostRow::getDailyPay)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return VehiclePayrollCostResponse.builder()
                .vehicleNumber(vehicleLabel)
                .startDate(startDate)
                .endDate(endDate)
                .rows(rows)
                .totalAmount(grandTotal)
                .build();
    }

    /** One replayed, vehicle-attributed earning for a staff member on a day. */
    private record StaffVehicleDayCost(Long userId, LocalDate date, String staffName, String role,
                                       Long vehicleId, String vehicleNumber, BigDecimal dailyPay,
                                       String payrollStatus) {}

    /**
     * Replays each PAID daily-rate payroll day by day and attributes the day's earning to the vehicle
     * the staff member actually worked (VSA → active order → lease → shift), using the SAME resolver
     * the payslip/attendance report use. Leased-vehicle days therefore attach to their vehicle instead
     * of being dropped. Days that resolve to no vehicle (idle/standby) are omitted — they surface in
     * the Payroll Difference report as the un-attributed remainder. {@code role} = "ALL" for every role.
     */
    private List<StaffVehicleDayCost> computeStaffVehicleDayCosts(Long tenantId, String role,
                                                                  LocalDate startDate, LocalDate endDate) {
        List<Payroll> payrolls = payrollRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        StaffVehicleDayResolver.Context ctx = staffVehicleDayResolver.buildContext(tenantId, startDate, endDate);
        List<StaffVehicleDayCost> out = new ArrayList<>();

        for (Payroll payroll : payrolls) {
            if (payroll.getPayrollStatus() != PayrollStatus.PAID) continue;
            if (payroll.getSalaryType() != null && "MONTHLY".equals(payroll.getSalaryType().name())) continue;
            if (payroll.getDailyRate() == null || payroll.getDailyRate().compareTo(BigDecimal.ZERO) <= 0) continue;
            if (role != null && !role.equalsIgnoreCase("ALL")
                    && payroll.getUser().getRoles().stream()
                            .noneMatch(r -> r.getName().name().equalsIgnoreCase(role))) continue;

            Long userId = payroll.getUser().getId();
            LocalDate from = payroll.getPayCycleStartDate().isBefore(startDate) ? startDate : payroll.getPayCycleStartDate();
            LocalDate to = payroll.getPayCycleEndDate().isAfter(endDate) ? endDate : payroll.getPayCycleEndDate();
            if (from.isAfter(to)) continue;

            boolean isCleaner = payroll.getUser().getRoles().stream()
                    .anyMatch(r -> r.getName() == com.feros.api.enums.RoleName.CLEANER);
            String userRole = payroll.getUser().getRoles().stream().findFirst()
                    .map(r -> r.getName().name()).orElse("UNKNOWN");
            String staffName = payroll.getUser().getName();
            String status = payroll.getPayrollStatus().name();

            List<Attendance> workedDays = attendanceRepository
                    .findByUserIdAndTenantIdAndAttendanceDateBetweenAndIsActiveTrueAndApprovalStatus(
                            userId, tenantId, from, to, AttendanceApprovalStatus.APPROVED)
                    .stream()
                    .filter(a -> {
                        String t = a.getAttendanceType().getName().toLowerCase();
                        return t.contains("present") || t.contains("half");
                    })
                    .toList();
            if (workedDays.isEmpty()) continue;

            for (Attendance record : workedDays) {
                LocalDate day = record.getAttendanceDate();
                boolean isHalf = record.getAttendanceType().getName().toLowerCase().contains("half");
                BigDecimal factor = isHalf ? new BigDecimal("0.5") : BigDecimal.ONE;

                // Shift-lease day: the earning is the shift pay (not the daily rate); vehicle from the
                // shift assignment (shift leases have no VSA). Mirrors payroll.
                if (leaseShiftPayResolver.isShiftDay(ctx.shiftCtx(), userId, day)) {
                    Vehicle sv = leaseShiftPayResolver.vehicle(ctx.shiftCtx(), userId, day);
                    if (sv == null) continue;
                    BigDecimal shiftDesPay = leaseShiftPayResolver.shiftPay(ctx.shiftCtx(), userId, day)
                            .multiply(factor).setScale(2, RoundingMode.HALF_UP);
                    out.add(new StaffVehicleDayCost(userId, day, staffName, userRole, sv.getId(),
                            sv.getRegistrationNumber(),
                            shiftDesPay.add(vehicleAllowance(sv, isCleaner, factor)), status));
                    continue;
                }

                // Vehicle actually worked that day (lease-aware). Idle/unassigned → no vehicle cost.
                Vehicle dayVehicle = staffVehicleDayResolver.resolve(ctx, userId, tenantId, day);
                if (dayVehicle == null) continue;
                BigDecimal desPay = payroll.getDailyRate().multiply(factor).setScale(2, RoundingMode.HALF_UP);
                out.add(new StaffVehicleDayCost(userId, day, staffName, userRole, dayVehicle.getId(),
                        dayVehicle.getRegistrationNumber(),
                        desPay.add(vehicleAllowance(dayVehicle, isCleaner, factor)), status));
            }
        }
        return out;
    }

    /** Per-day vehicle allowance for a staff member (driver extra pay, or cleaner extra pay), x factor. */
    private BigDecimal vehicleAllowance(Vehicle v, boolean isCleaner, BigDecimal factor) {
        if (isCleaner) {
            BigDecimal cp = v.getCleanerExtraPayPerDay();
            if (cp != null && cp.compareTo(BigDecimal.ZERO) > 0)
                return cp.multiply(factor).setScale(2, RoundingMode.HALF_UP);
        } else if (Boolean.TRUE.equals(v.getExtraPayEnabled()) && v.getExtraPayPerDay() != null) {
            return v.getExtraPayPerDay().multiply(factor).setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO;
    }

    @Override
    @Transactional(readOnly = true)
    public PayrollDifferenceResponse getPayrollDifference(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Payroll> payrolls = payrollRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);

        // Vehicle-attributed pay per user, from the exact same replay as the Vehicle Cost report, so
        // the identity below holds by construction: gross = vehicleCost + difference.
        Map<Long, BigDecimal> vehCostByUser = computeStaffVehicleDayCosts(tenantId, "ALL", startDate, endDate)
                .stream().collect(Collectors.groupingBy(StaffVehicleDayCost::userId,
                        Collectors.reducing(BigDecimal.ZERO, StaffVehicleDayCost::dailyPay, BigDecimal::add)));

        List<PayrollDifferenceRow> rows = new ArrayList<>();
        BigDecimal tGross = BigDecimal.ZERO, tVeh = BigDecimal.ZERO, tDiff = BigDecimal.ZERO,
                tBonus = BigDecimal.ZERO, tOt = BigDecimal.ZERO, tOther = BigDecimal.ZERO;

        for (Payroll p : payrolls) {
            BigDecimal gross = p.getGrossPay() != null ? p.getGrossPay() : BigDecimal.ZERO;
            BigDecimal veh = vehCostByUser.getOrDefault(p.getUser().getId(), BigDecimal.ZERO);
            BigDecimal diff = gross.subtract(veh);
            BigDecimal bonus = p.getTripBonus() != null ? p.getTripBonus() : BigDecimal.ZERO;
            BigDecimal ot = p.getOvertimePay() != null ? p.getOvertimePay() : BigDecimal.ZERO;
            BigDecimal other = diff.subtract(bonus).subtract(ot);

            tGross = tGross.add(gross); tVeh = tVeh.add(veh); tDiff = tDiff.add(diff);
            tBonus = tBonus.add(bonus); tOt = tOt.add(ot); tOther = tOther.add(other);

            if (diff.compareTo(BigDecimal.ZERO) != 0) {
                rows.add(PayrollDifferenceRow.builder()
                        .employeeName(p.getUser().getName())
                        .role(p.getUser().getRoles().stream().map(r -> r.getName().name()).findFirst().orElse("—"))
                        .grossPay(gross).vehicleCost(veh).difference(diff)
                        .tripBonus(bonus).overtimePay(ot).otherPay(other)
                        .build());
            }
        }
        rows.sort(Comparator.comparing(PayrollDifferenceRow::getDifference).reversed());

        return PayrollDifferenceResponse.builder()
                .startDate(startDate).endDate(endDate)
                .totalGross(tGross).totalVehicleCost(tVeh).totalDifference(tDiff)
                .totalTripBonus(tBonus).totalOvertime(tOt).totalOther(tOther)
                .rows(rows).build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PayrollSummaryReportRow> getPayrollSummary(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Payroll> payrolls = payrollRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        Map<Long, StaffProfile> profileMap = buildProfileMap(tenantId);
        return payrolls.stream().map(p -> {
            StaffProfile profile = profileMap.get(p.getUser().getId());
            return PayrollSummaryReportRow.builder()
                    .payrollId(p.getId())
                    .employeeName(p.getUser().getName())
                    .role(p.getUser().getRoles().stream().map(r -> r.getName().name()).findFirst().orElse("—"))
                    .designation(profile != null && profile.getDesignation() != null ? profile.getDesignation().getName() : "—")
                    .payCycleStart(p.getPayCycleStartDate())
                    .payCycleEnd(p.getPayCycleEndDate())
                    .presentDays(p.getPresentDays() != null ? p.getPresentDays() : 0)
                    .absentDays(p.getAbsentDays() != null ? p.getAbsentDays() : 0)
                    .halfDays(p.getHalfDays() != null ? p.getHalfDays() : 0)
                    .leaveDays(p.getLeaveDays() != null ? p.getLeaveDays() : 0)
                    .totalDays(p.getTotalDays() != null ? p.getTotalDays() : 0)
                    .basicPay(p.getBasicPay())
                    .overtimePay(p.getOvertimePay())
                    .tripBonus(p.getTripBonus())
                    .vehicleExtraPay(p.getVehicleExtraPay())
                    .grossPay(p.getGrossPay())
                    .totalDeductions(p.getTotalDeductions())
                    .netPay(p.getNetPay())
                    .payrollStatus(p.getPayrollStatus() != null ? p.getPayrollStatus().name() : "—")
                    .paymentDate(p.getPaymentDate())
                    .paymentMode(p.getPaymentMode() != null ? p.getPaymentMode().name() : "—")
                    .bankName(profile != null ? profile.getBankName() : null)
                    .accountNumber(profile != null ? profile.getAccountNumber() : null)
                    .ifscCode(profile != null ? profile.getIfscCode() : null)
                    .accountHolderName(profile != null ? profile.getAccountHolderName() : null)
                    .build();
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SalaryRegisterRow> getSalaryRegister(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Payroll> payrolls = payrollRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        Map<Long, StaffProfile> profileMap = buildProfileMap(tenantId);

        List<Long> payrollIds = payrolls.stream().map(Payroll::getId).toList();
        Map<Long, List<PayrollDeduction>> deductionsByPayroll = payrollDeductionRepository
                .findByPayrollIdInAndIsActiveTrue(payrollIds).stream()
                .collect(Collectors.groupingBy(d -> d.getPayroll().getId()));

        return payrolls.stream().map(p -> {
            StaffProfile profile = profileMap.get(p.getUser().getId());
            List<PayrollDeduction> deductions = deductionsByPayroll.getOrDefault(p.getId(), List.of());
            String deductionsDetail = deductions.stream()
                    .map(d -> d.getDeductionType().getName() + ": " + d.getAmount().toPlainString())
                    .collect(Collectors.joining(", "));

            return SalaryRegisterRow.builder()
                    .payrollId(p.getId())
                    .employeeName(p.getUser().getName())
                    .role(p.getUser().getRoles().stream().map(r -> r.getName().name()).findFirst().orElse("—"))
                    .designation(profile != null && profile.getDesignation() != null ? profile.getDesignation().getName() : "—")
                    .payCycleStart(p.getPayCycleStartDate())
                    .payCycleEnd(p.getPayCycleEndDate())
                    .presentDays(p.getPresentDays() != null ? p.getPresentDays() : 0)
                    .absentDays(p.getAbsentDays() != null ? p.getAbsentDays() : 0)
                    .halfDays(p.getHalfDays() != null ? p.getHalfDays() : 0)
                    .leaveDays(p.getLeaveDays() != null ? p.getLeaveDays() : 0)
                    .totalDays(p.getTotalDays() != null ? p.getTotalDays() : 0)
                    .dailyRate(p.getDailyRate())
                    .basicPay(p.getBasicPay())
                    .overtimePay(p.getOvertimePay())
                    .tripBonus(p.getTripBonus())
                    .vehicleExtraPay(p.getVehicleExtraPay())
                    .grossPay(p.getGrossPay())
                    .deductionsDetail(deductionsDetail.isEmpty() ? "—" : deductionsDetail)
                    .totalDeductions(p.getTotalDeductions())
                    .netPay(p.getNetPay())
                    .payrollStatus(p.getPayrollStatus() != null ? p.getPayrollStatus().name() : "—")
                    .paymentDate(p.getPaymentDate())
                    .paymentMode(p.getPaymentMode() != null ? p.getPaymentMode().name() : "—")
                    .referenceNumber(p.getReferenceNumber())
                    .bankName(profile != null ? profile.getBankName() : null)
                    .accountNumber(profile != null ? profile.getAccountNumber() : null)
                    .ifscCode(profile != null ? profile.getIfscCode() : null)
                    .accountHolderName(profile != null ? profile.getAccountHolderName() : null)
                    .build();
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<AdvanceRegisterRow> getAdvanceRegister(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return salaryAdvanceRepository
                .findByTenantIdAndAdvanceDateBetweenAndIsActiveTrueOrderByAdvanceDateDesc(tenantId, startDate, endDate)
                .stream().map(a -> AdvanceRegisterRow.builder()
                        .advanceId(a.getId())
                        .employeeName(a.getUser().getName())
                        .role(a.getUser().getRoles().stream().map(r -> r.getName().name()).findFirst().orElse("—"))
                        .advanceDate(a.getAdvanceDate())
                        .amount(a.getAmount())
                        .totalRepaid(a.getTotalRepaid())
                        .balanceAmount(a.getBalanceAmount())
                        .fullyRepaid(Boolean.TRUE.equals(a.getIsFullyRepaid()))
                        .reason(a.getReason())
                        .approvedBy(a.getApprovedBy() != null ? a.getApprovedBy().getName() : "—")
                        .build())
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PayrollByRoleRow> getPayrollByRole(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Payroll> payrolls = payrollRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate);
        Map<String, List<Payroll>> byRole = payrolls.stream().collect(Collectors.groupingBy(p ->
                p.getUser().getRoles().stream().map(r -> r.getName().name()).findFirst().orElse("UNKNOWN")));

        return byRole.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> {
                    List<Payroll> group = e.getValue();
                    long distinctEmployees = group.stream().map(p -> p.getUser().getId()).distinct().count();
                    BigDecimal totalGross = group.stream().map(p -> p.getGrossPay() != null ? p.getGrossPay() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal totalDed = group.stream().map(p -> p.getTotalDeductions() != null ? p.getTotalDeductions() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal totalNet = group.stream().map(p -> p.getNetPay() != null ? p.getNetPay() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);
                    return PayrollByRoleRow.builder()
                            .role(e.getKey())
                            .employeeCount((int) distinctEmployees)
                            .totalGrossPay(totalGross)
                            .totalDeductions(totalDed)
                            .totalNetPay(totalNet)
                            .build();
                }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PayrollYtdRow> getPayrollYtd(int year) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDate from = LocalDate.of(year, 1, 1);
        LocalDate to = LocalDate.of(year, 12, 31);
        List<Payroll> payrolls = payrollRepository.findByTenantIdAndDateRange(tenantId, from, to);
        Map<Long, StaffProfile> profileMap = buildProfileMap(tenantId);

        Map<Long, List<Payroll>> byUser = payrolls.stream().collect(Collectors.groupingBy(p -> p.getUser().getId()));
        return byUser.values().stream().map(group -> {
            Payroll first = group.get(0);
            StaffProfile profile = profileMap.get(first.getUser().getId());
            int totalPresent = group.stream().mapToInt(p -> p.getPresentDays() != null ? p.getPresentDays() : 0).sum();
            BigDecimal totalGross = group.stream().map(p -> p.getGrossPay() != null ? p.getGrossPay() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal totalDed = group.stream().map(p -> p.getTotalDeductions() != null ? p.getTotalDeductions() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal totalNet = group.stream().map(p -> p.getNetPay() != null ? p.getNetPay() : BigDecimal.ZERO).reduce(BigDecimal.ZERO, BigDecimal::add);
            return PayrollYtdRow.builder()
                    .employeeName(first.getUser().getName())
                    .role(first.getUser().getRoles().stream().map(r -> r.getName().name()).findFirst().orElse("—"))
                    .designation(profile != null && profile.getDesignation() != null ? profile.getDesignation().getName() : "—")
                    .totalPresentDays(totalPresent)
                    .totalGrossPay(totalGross)
                    .totalDeductions(totalDed)
                    .totalNetPay(totalNet)
                    .bankName(profile != null ? profile.getBankName() : null)
                    .accountNumber(profile != null ? profile.getAccountNumber() : null)
                    .ifscCode(profile != null ? profile.getIfscCode() : null)
                    .accountHolderName(profile != null ? profile.getAccountHolderName() : null)
                    .build();
        }).sorted(Comparator.comparing(PayrollYtdRow::getEmployeeName)).toList();
    }

    // ── Technician Performance ─────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<TechnicianPerformanceRow> getTechnicianPerformance(LocalDate startDate, LocalDate endDate) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<VehicleServiceTask> tasks = vehicleServiceTaskRepository
                .findByTenantIdAndServiceDateRange(tenantId, startDate, endDate);

        Map<Long, List<VehicleServiceTask>> byTechnician = tasks.stream()
                .collect(Collectors.groupingBy(t -> t.getAssignedMechanic().getId()));

        Map<Long, StaffProfile> profileMap = buildProfileMap(tenantId);

        return byTechnician.entrySet().stream().map(entry -> {
            List<VehicleServiceTask> techTasks = entry.getValue();
            User technician = techTasks.get(0).getAssignedMechanic();

            int tasksAssigned          = techTasks.size();
            int tasksCompleted         = (int) techTasks.stream().filter(t -> t.getStatus().name().equals("COMPLETED")).count();
            int tasksTechnicianClosed  = (int) techTasks.stream().filter(t -> t.getStatus().name().equals("MECHANIC_CLOSED")).count();
            int tasksInProgress        = (int) techTasks.stream().filter(t -> t.getStatus().name().equals("IN_PROGRESS")).count();
            long servicesWorkedOn      = techTasks.stream().map(t -> t.getService().getId()).distinct().count();

            List<Long> durations = techTasks.stream()
                    .filter(t -> t.getMechanicStartedAt() != null && t.getMechanicClosedAt() != null)
                    .map(t -> Duration.between(t.getMechanicStartedAt(), t.getMechanicClosedAt()).toMinutes())
                    .filter(m -> m > 0)
                    .toList();
            BigDecimal avgDuration = durations.isEmpty() ? null
                    : BigDecimal.valueOf(durations.stream().mapToLong(Long::longValue).average().orElse(0))
                            .setScale(1, RoundingMode.HALF_UP);

            StaffProfile profile = profileMap.get(technician.getId());
            String designation = profile != null && profile.getDesignation() != null
                    ? profile.getDesignation().getName() : "—";

            return TechnicianPerformanceRow.builder()
                    .technicianId(technician.getId())
                    .technicianName(technician.getName())
                    .designation(designation)
                    .tasksAssigned(tasksAssigned)
                    .tasksCompleted(tasksCompleted)
                    .tasksTechnicianClosed(tasksTechnicianClosed)
                    .tasksInProgress(tasksInProgress)
                    .servicesWorkedOn((int) servicesWorkedOn)
                    .avgDurationMinutes(avgDuration)
                    .build();
        }).sorted(Comparator.comparing(TechnicianPerformanceRow::getTechnicianName)).toList();
    }

    // ── Staff Directory ────────────────────────────────────────────────────────
    @Override
    @Transactional(readOnly = true)
    public List<StaffDirectoryRow> getStaffDirectory() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        return staffProfileRepository.findDirectoryByTenantId(tenantId).stream()
                .map(this::toDirectoryRow)
                .sorted(Comparator.comparing(StaffDirectoryRow::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /**
     * Maps a staff profile to the full directory row. Carries every onboarding/add-edit
     * field (personal, address, emergency, bank, Aadhaar, licence, nominee, payroll, access)
     * excluding only secrets (PIN) and internal audit columns. Bank/Aadhaar numbers are
     * shown in full — the directory endpoint is admin-restricted and tenant-scoped.
     */
    private StaffDirectoryRow toDirectoryRow(StaffProfile sp) {
        User u = sp.getUser();
        String role = u.getRoles().stream()
                .map(r -> r.getName().name())
                .sorted()
                .collect(Collectors.joining(", "));
        return StaffDirectoryRow.builder()
                .staffId(sp.getId())
                .name(u.getName())
                .staffNo(u.getUserNumber())
                .role(role.isBlank() ? "—" : role)
                .designation(sp.getDesignation() != null ? sp.getDesignation().getName() : null)
                .employmentType(sp.getEmploymentType() != null ? sp.getEmploymentType().getName() : null)
                .status(Boolean.FALSE.equals(u.getIsActive()) ? "Inactive" : "Active")
                .phone(u.getPhone())
                .dateOfBirth(sp.getDateOfBirth() != null ? sp.getDateOfBirth().toString() : null)
                .joiningDate(sp.getJoiningDate() != null ? sp.getJoiningDate().toString() : null)
                .address(sp.getAddress())
                .city(sp.getCity() != null ? sp.getCity().getName() : null)
                .state(sp.getState() != null ? sp.getState().getName() : null)
                .pincode(sp.getPincode())
                .emergencyContactName(sp.getEmergencyContactName())
                .emergencyContactPhone(sp.getEmergencyContactPhone())
                .bankName(sp.getBankName())
                .bankBranchName(sp.getBankBranchName())
                .accountHolderName(sp.getAccountHolderName())
                .accountNumber(sp.getAccountNumber())
                .ifscCode(sp.getIfscCode())
                .aadharNumber(sp.getAadharNumber())
                .aadharName(sp.getAadharName())
                .panNumber(sp.getPanNumber())
                .licenseNumber(sp.getLicenseNumber())
                .licenseExpiryDate(sp.getLicenseExpiryDate() != null ? sp.getLicenseExpiryDate().toString() : null)
                .nomineeName(sp.getNomineeName())
                .nomineeRelation(sp.getNomineeRelation())
                .nomineeDateOfBirth(sp.getNomineeDateOfBirth() != null ? sp.getNomineeDateOfBirth().toString() : null)
                .nomineeAadharNumber(sp.getNomineeAadharNumber())
                .salaryType(sp.getSalaryType() != null ? sp.getSalaryType().name() : null)
                .monthlySalary(sp.getMonthlySalary() != null ? sp.getMonthlySalary().toPlainString() : null)
                .allowedOffDays(sp.getAllowedOffDays() != null ? String.valueOf(sp.getAllowedOffDays()) : null)
                .skipCalendar(Boolean.TRUE.equals(sp.getSkipCalendar()) ? "Yes" : "No")
                .canAccessVehicles(Boolean.TRUE.equals(sp.getCanAccessVehicles()) ? "Yes" : "No")
                .canAccessEquipment(Boolean.TRUE.equals(sp.getCanAccessEquipment()) ? "Yes" : "No")
                .canAccessLeases(Boolean.TRUE.equals(sp.getCanAccessLeases()) ? "Yes" : "No")
                .profilePhotoUrl(sp.getProfilePhotoUrl())
                .build();
    }

    // ── Role-wise Staff Statistics ──────────────────────────────────────────────
    @Override
    @Transactional(readOnly = true)
    public StaffRoleStatsResponse getStaffRoleStats() {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        LocalDate today = TimeUtil.today();
        java.time.YearMonth thisMonth = java.time.YearMonth.from(today);
        java.time.YearMonth prevMonth = thisMonth.minusMonths(1);
        LocalDateTime monthStart = thisMonth.atDay(1).atStartOfDay();  // also = end of previous month

        List<StaffProfile> profiles = staffProfileRepository.findDirectoryByTenantId(tenantId);

        // role -> running stat (keyed by joined role label so multi-role staff count once)
        Map<String, int[]> byRole = new java.util.LinkedHashMap<>();  // [added, deactivated, prevTotal]
        List<StaffDirectoryRow> newJoiners = new java.util.ArrayList<>();

        for (StaffProfile sp : profiles) {
            User u = sp.getUser();
            String role = u.getRoles().stream().map(r -> r.getName().name()).sorted()
                    .collect(Collectors.joining(", "));
            if (role.isBlank()) role = "—";
            int[] s = byRole.computeIfAbsent(role, k -> new int[3]);

            LocalDateTime createdAt = sp.getCreatedAt();
            boolean active = Boolean.TRUE.equals(u.getIsActive());
            // deactivation instant: explicit column, else fall back to last update
            LocalDateTime deactivatedAt = !active
                    ? (u.getDeactivatedAt() != null ? u.getDeactivatedAt() : u.getUpdatedAt())
                    : null;

            if (createdAt != null && !createdAt.isBefore(monthStart)) s[0]++;          // added this month
            if (deactivatedAt != null && !deactivatedAt.isBefore(monthStart)) s[1]++;   // deactivated this month
            // headcount as of end of previous month: existed by then and not yet deactivated
            boolean existedByPrevEnd = createdAt != null && createdAt.isBefore(monthStart);
            boolean goneByPrevEnd = deactivatedAt != null && deactivatedAt.isBefore(monthStart);
            if (existedByPrevEnd && !goneByPrevEnd) s[2]++;

            // new joiners list (by HR joining date, else record creation date)
            LocalDate joined = sp.getJoiningDate() != null ? sp.getJoiningDate()
                    : (createdAt != null ? createdAt.toLocalDate() : null);
            if (joined != null && java.time.YearMonth.from(joined).equals(thisMonth)) {
                StaffDirectoryRow row = toDirectoryRow(sp);
                row.setJoiningDate(joined.toString());   // HR joining date, else record creation date
                newJoiners.add(row);
            }
        }

        List<StaffRoleStatRow> roleStats = byRole.entrySet().stream()
                .map(e -> StaffRoleStatRow.builder()
                        .role(e.getKey())
                        .addedThisMonth(e.getValue()[0])
                        .deactivatedThisMonth(e.getValue()[1])
                        .totalPreviousMonth(e.getValue()[2])
                        .build())
                .sorted(Comparator.comparing(StaffRoleStatRow::getRole, String.CASE_INSENSITIVE_ORDER))
                .toList();
        newJoiners.sort(Comparator.comparing(StaffDirectoryRow::getName, String.CASE_INSENSITIVE_ORDER));

        return StaffRoleStatsResponse.builder()
                .currentMonthLabel(thisMonth.toString())
                .previousMonthLabel(prevMonth.toString())
                .roleStats(roleStats)
                .newJoiners(newJoiners)
                .build();
    }

    private Map<Long, StaffProfile> buildProfileMap(Long tenantId) {
        return staffProfileRepository.findByTenantIdAndIsActiveTrue(tenantId).stream()
                .collect(Collectors.toMap(p -> p.getUser().getId(), p -> p, (a, b) -> a));
    }

    // ── Daily Fleet Attendance ─────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public DailyFleetAttendanceReport getDailyFleetAttendance(LocalDate date, TripScope scope) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        List<Vehicle> vehicles = vehicleRepository.findByTenantIdAndTripScopeAndIsActiveTrue(tenantId, scope);

        // attendance-centric: same truth source as HR → Attendance → Daily Attendance
        List<Attendance> presentRecords = attendanceRepository
                .findByTenantIdAndDateRange(tenantId, date, date).stream()
                .filter(a -> a.getApprovalStatus() == AttendanceApprovalStatus.APPROVED
                          || a.getApprovalStatus() == AttendanceApprovalStatus.PENDING)
                .toList();

        Map<Long, List<VehicleStaffAssignment>> userAssignments = buildUserAssignmentMap(tenantId, date, date);
        List<StaffVehicleDayResolver.LeaseSpan> leaseDriverSpans = buildLeaseDriverSpans(tenantId, date, date);
        List<StaffVehicleDayResolver.LeaseSpan> leaseCleanerSpans = buildLeaseCleanerSpans(tenantId, date, date);
        Map<Long, Long> leaseHolderByVehicle = buildLeaseHolderByVehicle(tenantId, date, date);
        Map<Long, Long> leaseCleanerHolderByVehicle = buildLeaseCleanerHolderByVehicle(tenantId, date, date);
        com.feros.api.service.LeaseShiftPayResolver.Context shiftCtx = leaseShiftPayResolver.buildContext(tenantId, date, date);

        // resolve vehicle per person using same logic as HR attendance (max assignedFrom+createdAt + swap-dedup)
        Map<String, String> vehicleDriverMap  = new HashMap<>();
        Map<String, String> vehicleCleanerMap = new HashMap<>();
        // present drivers/cleaners who took attendance but have NO vehicle assigned ("Empty" view)
        List<String> unassignedDrivers  = new java.util.ArrayList<>();
        List<String> unassignedCleaners = new java.util.ArrayList<>();
        for (Attendance att : presentRecords) {
            String reg = resolveVehicleForDate(userAssignments, leaseDriverSpans, leaseCleanerSpans, leaseHolderByVehicle, leaseCleanerHolderByVehicle, shiftCtx, att.getUser().getId(), tenantId, date);
            String role = primaryRole(att.getUser());
            if ("—".equals(reg)) {
                if ("DRIVER".equals(role))       unassignedDrivers.add(att.getUser().getName());
                else if ("CLEANER".equals(role)) unassignedCleaners.add(att.getUser().getName());
                continue;
            }
            if ("DRIVER".equals(role))       vehicleDriverMap.put(reg,  att.getUser().getName());
            else if ("CLEANER".equals(role)) vehicleCleanerMap.put(reg, att.getUser().getName());
        }
        unassignedDrivers.sort(String.CASE_INSENSITIVE_ORDER);
        unassignedCleaners.sort(String.CASE_INSENSITIVE_ORDER);

        String scopeLabel = scope == TripScope.INTRA_STATE ? "Local" : "Out Station";

        // Shift-lease vehicles carry a crew PER SHIFT, not one per vehicle — list them all
        // ("S1 <name> · S2 <name> …"), driver and cleaner independently. Closed leases ignored.
        Map<String, String> shiftDriverByVehicle = new HashMap<>();
        Map<String, String> shiftCleanerByVehicle = new HashMap<>();
        java.util.Set<String> shiftRegs = new java.util.HashSet<>();
        java.util.Set<String> leaseRegs = new java.util.HashSet<>();
        leaseShiftAssignmentRepository.findOverlappingByTenantId(tenantId, date, date).stream()
                .filter(a -> a.getLeaseVehicleAssignment().getLease().getStatus() != com.feros.api.enums.LeaseStatus.CLOSED)
                .sorted(Comparator.comparingInt(a -> a.getLeaseShift().getShiftNumber()))
                .forEach(a -> {
                    String reg = a.getLeaseVehicleAssignment().getVehicle().getRegistrationNumber();
                    int sn = a.getLeaseShift().getShiftNumber();
                    shiftRegs.add(reg);
                    leaseRegs.add(reg);
                    if (a.getDriverStaff() != null && a.getDriverStaff().getUser() != null)
                        shiftDriverByVehicle.merge(reg, "S" + sn + " " + a.getDriverStaff().getUser().getName(), (o, n) -> o + "\n" + n);
                    if (a.getCleanerStaff() != null && a.getCleanerStaff().getUser() != null)
                        shiftCleanerByVehicle.merge(reg, "S" + sn + " " + a.getCleanerStaff().getUser().getName(), (o, n) -> o + "\n" + n);
                });
        // Standing-lease (non-shift) vehicles are leases too — tag them
        Map<Long, String> regByVehicleId = vehicles.stream()
                .collect(Collectors.toMap(Vehicle::getId, Vehicle::getRegistrationNumber, (x, y) -> x));
        java.util.stream.Stream.concat(leaseHolderByVehicle.keySet().stream(), leaseCleanerHolderByVehicle.keySet().stream())
                .map(regByVehicleId::get).filter(Objects::nonNull).forEach(leaseRegs::add);

        List<DailyFleetAttendanceRow> rows = vehicles.stream().map(v -> {
            String reg = v.getRegistrationNumber();
            boolean shiftVeh = shiftRegs.contains(reg);
            return DailyFleetAttendanceRow.builder()
                    .registrationNumber(reg)
                    .scope(scopeLabel)
                    .vehicleType(v.getVehicleType() != null ? v.getVehicleType().getName() : "—")
                    .driverName(shiftVeh ? shiftDriverByVehicle.getOrDefault(reg, "—") : vehicleDriverMap.getOrDefault(reg,  "—"))
                    .cleanerName(shiftVeh ? shiftCleanerByVehicle.getOrDefault(reg, "—") : vehicleCleanerMap.getOrDefault(reg, "—"))
                    .isLease(leaseRegs.contains(reg))
                    .build();
        }).sorted(Comparator.comparing(r -> r.getRegistrationNumber().toUpperCase())).toList();

        int drivers = (int) rows.stream().filter(r -> !"—".equals(r.getDriverName())).count();
        int cleaners = (int) rows.stream().filter(r -> !"—".equals(r.getCleanerName())).count();
        int unassigned = vehicles.size() - drivers;
        int empty = unassignedDrivers.size() + unassignedCleaners.size();

        return DailyFleetAttendanceReport.builder()
                .date(date)
                .scope(scopeLabel)
                .totalVehicles(vehicles.size())
                .drivers(drivers)
                .cleaners(cleaners)
                .unassigned(unassigned)
                .empty(empty)
                .unassignedDrivers(unassignedDrivers)
                .unassignedCleaners(unassignedCleaners)
                .rows(rows)
                .build();
    }

    // ── Daily Machine Attendance (equipment crew: operator + cleaner) ───────────

    @Override
    @Transactional(readOnly = true)
    public DailyMachineAttendanceReport getDailyMachineAttendance(LocalDate date) {
        Long tenantId = SecurityUtil.getCurrentTenantId();

        List<com.feros.api.entity.Equipment> machines = equipmentRepository.findByTenantId(tenantId).stream()
                .filter(e -> Boolean.TRUE.equals(e.getIsActive()))
                .toList();

        Map<String, String> operatorByMachine = new HashMap<>();
        Map<String, String> cleanerByMachine = new HashMap<>();

        // Shift crew — per-shift labelled "S{n} <name>", merged across shifts (operator + cleaner independently)
        machineShiftAssignmentRepository.findOverlappingByTenantId(tenantId, date, date).stream()
                .sorted(Comparator.comparingInt(a -> a.getWorkOrderShift().getShiftNumber()))
                .forEach(a -> {
                    String reg = equipLabel(a.getMachineAssignment().getEquipment());
                    int sn = a.getWorkOrderShift().getShiftNumber();
                    String op = crewName(a.getOperatorStaff(), a.getClientOperatorName());
                    String cl = crewName(a.getCleanerStaff(), a.getClientCleanerName());
                    if (op != null) operatorByMachine.merge(reg, "S" + sn + " " + op, (o, n) -> o + "\n" + n);
                    if (cl != null) cleanerByMachine.merge(reg, "S" + sn + " " + cl, (o, n) -> o + "\n" + n);
                });

        // Standing crew — plain name; logs win (override shift), same precedence as the register
        java.time.LocalDateTime from = date.atStartOfDay(), to = date.atTime(23, 59, 59);
        for (com.feros.api.entity.MachineOperatorAssignmentLog l : machineOperatorLogRepository.findOverlappingByTenantId(tenantId, from, to))
            if (l.getOperatorStaff() != null && l.getOperatorStaff().getUser() != null)
                operatorByMachine.put(equipLabel(l.getMachineAssignment().getEquipment()), l.getOperatorStaff().getUser().getName());
        for (com.feros.api.entity.MachineCleanerAssignmentLog l : machineCleanerLogRepository.findOverlappingByTenantId(tenantId, from, to))
            if (l.getCleanerStaff() != null && l.getCleanerStaff().getUser() != null)
                cleanerByMachine.put(equipLabel(l.getMachineAssignment().getEquipment()), l.getCleanerStaff().getUser().getName());

        List<DailyMachineAttendanceRow> rows = machines.stream().map(m -> {
            String reg = equipLabel(m);
            return DailyMachineAttendanceRow.builder()
                    .registrationNumber(reg)
                    .equipmentType(m.getEquipmentType() != null ? m.getEquipmentType().getName() : "—")
                    .operatorName(operatorByMachine.getOrDefault(reg, "—"))
                    .cleanerName(cleanerByMachine.getOrDefault(reg, "—"))
                    .build();
        }).sorted(Comparator.comparing(r -> r.getRegistrationNumber() == null ? "" : r.getRegistrationNumber().toUpperCase())).toList();

        int operators = (int) rows.stream().filter(r -> !"—".equals(r.getOperatorName())).count();
        int cleaners = (int) rows.stream().filter(r -> !"—".equals(r.getCleanerName())).count();
        int empty = (int) rows.stream().filter(r -> "—".equals(r.getOperatorName()) && "—".equals(r.getCleanerName())).count();

        return DailyMachineAttendanceReport.builder()
                .date(date)
                .totalMachines(machines.size())
                .operators(operators)
                .cleaners(cleaners)
                .unassigned(machines.size() - operators)
                .empty(empty)
                .rows(rows)
                .build();
    }

    /** Own-staff name, else client-provided crew name tagged "(Client)", else null. */
    private static String crewName(com.feros.api.entity.StaffProfile sp, String clientName) {
        if (sp != null && sp.getUser() != null) return sp.getUser().getName();
        if (clientName != null && !clientName.isBlank()) return clientName + " (Client)";
        return null;
    }

    // ── Trip Summary ─────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<TripSummaryRow> getTripSummary(LocalDate startDate, LocalDate endDate, String orderNumber) {
        Long tenantId = SecurityUtil.getCurrentTenantId();
        List<Lr> lrs = lrRepository.findByTenantIdAndDateRange(tenantId, startDate, endDate).stream()
                .filter(lr -> !Boolean.TRUE.equals(lr.getOrder().getIsPol()))
                .toList();

        if (orderNumber != null && !orderNumber.isBlank()) {
            String filter = orderNumber.trim().toUpperCase();
            lrs = lrs.stream()
                    .filter(lr -> lr.getOrder().getOrderNumber().toUpperCase().contains(filter))
                    .toList();
        }

        return lrs.stream().map(lr -> {
            Order order = lr.getOrder();
            OrderVehicleAllocation alloc = lr.getVehicleAllocation();
            Vehicle vehicle = alloc != null ? alloc.getVehicle() : null;

            java.time.LocalDateTime tripStart = meterReadingRepository
                    .findTopByLrIdAndReadingTypeAndIsActiveTrueOrderByRecordedAtAsc(lr.getId(), MeterReadingType.TRIP_START)
                    .map(com.feros.api.entity.VehicleMeterReading::getRecordedAt)
                    .orElse(null);
            java.time.LocalDateTime deliveredAt = meterReadingRepository
                    .findTopByLrIdAndReadingTypeAndIsActiveTrueOrderByRecordedAtAsc(lr.getId(), MeterReadingType.TRIP_END)
                    .map(com.feros.api.entity.VehicleMeterReading::getRecordedAt)
                    .orElse(lr.getDeliveredAt());
            Double durationHours = null;
            if (tripStart != null && deliveredAt != null) {
                long minutes = Duration.between(tripStart, deliveredAt).toMinutes();
                if (minutes >= 0) durationHours = Math.round(minutes / 60.0 * 100.0) / 100.0;
            }

            return TripSummaryRow.builder()
                    .clientName(order.getClient() != null ? order.getClient().getClientName() : "—")
                    .orderNumber(order.getOrderNumber())
                    .orderCreatedAt(order.getCreatedAt())
                    .material(order.getMaterialType() != null ? order.getMaterialType().getName() : "—")
                    .lrNumber(lr.getLrNumber())
                    .lrCreatedAt(lr.getCreatedAt())
                    .registrationNumber(vehicle != null ? vehicle.getRegistrationNumber() : "—")
                    .vehicleScope(vehicle != null && vehicle.getTripScope() != null ? vehicle.getTripScope().name() : "—")
                    .vehicleAssignedAt(alloc != null ? alloc.getCreatedAt() : null)
                    .tripStartTime(tripStart)
                    .tripEndTime(deliveredAt)
                    .driverName(lr.getDriver() != null ? lr.getDriver().getName() : "—")
                    .lrStatus(lr.getLrStatus().name())
                    .durationHours(durationHours)
                    .build();
        }).toList();
    }
}
