package com.feros.api.controller;

import com.feros.api.dto.response.ApiResponse;
import com.feros.api.dto.response.report.*;
import com.feros.api.enums.TripScope;
import com.feros.api.service.ReportService;
import com.feros.api.util.ReportExportUtil;
import com.feros.api.util.TimeUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/reports")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OFFICE_STAFF')")
public class ReportController {

    private final ReportService reportService;
    private final com.feros.api.repository.TenantRepository tenantRepository;

    private static final String DATE_FORMAT = "yyyy-MM-dd";

    // ── Equipment crew: operator/cleaner assignments ───────────────────────────

    @GetMapping("/equipment/operator-assignments")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OFFICE_STAFF','SUPERVISOR')")
    public ResponseEntity<ApiResponse<List<OperatorAssignmentRow>>> getOperatorAssignments(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Operator assignments fetched",
                reportService.getOperatorAssignments(startDate, endDate)));
    }

    @GetMapping("/equipment/operator-assignments/export")
    public ResponseEntity<byte[]> exportOperatorAssignments(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<OperatorAssignmentRow> rows = reportService.getOperatorAssignments(startDate, endDate);
        String[] headers = {"Staff", "Role", "Machine", "Equipment Type", "Work Order", "Client", "Type", "From", "To", "Pay"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getStaffName()), safe(r.getRole()), safe(r.getMachine()), safe(r.getEquipmentType()),
                safe(r.getWorkOrderNumber()), safe(r.getClientName()), safe(r.getAssignmentType()),
                r.getFromDate() != null ? r.getFromDate().toString() : "—",
                r.getToDate() != null ? r.getToDate().toString() : "Active",
                r.getPay() != null ? r.getPay().toPlainString() : "—",
        }).toList();
        return export("operator-assignments", "Operator / Cleaner Assignments", headers, data, format);
    }

    // ── Equipment crew: machine staff cost ─────────────────────────────────────

    @GetMapping("/equipment/machine-staff-cost")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OFFICE_STAFF')")
    public ResponseEntity<ApiResponse<List<MachineStaffCostRow>>> getMachineStaffCost(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Machine staff cost fetched",
                reportService.getMachineStaffCost(startDate, endDate)));
    }

    @GetMapping("/equipment/machine-staff-cost/export")
    public ResponseEntity<byte[]> exportMachineStaffCost(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<MachineStaffCostRow> rows = reportService.getMachineStaffCost(startDate, endDate);
        String[] headers = {"Machine", "Equipment Type", "Work Order", "Client", "Operator Cost", "Cleaner Cost", "Total"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getMachine()), safe(r.getEquipmentType()), safe(r.getWorkOrderNumber()), safe(r.getClientName()),
                r.getOperatorCost() != null ? r.getOperatorCost().toPlainString() : "0",
                r.getCleanerCost() != null ? r.getCleanerCost().toPlainString() : "0",
                r.getTotalCost() != null ? r.getTotalCost().toPlainString() : "0",
        }).toList();
        return export("machine-staff-cost", "Machine Staff Cost", headers, data, format);
    }

    // ══ Equipment mirrors of the vehicle report set ════════════════════════════

    @GetMapping("/equipment/master")
    public ResponseEntity<ApiResponse<List<EquipmentMasterRow>>> getEquipmentMaster() {
        return ResponseEntity.ok(ApiResponse.success("Equipment master fetched", reportService.getEquipmentMaster()));
    }

    @GetMapping("/equipment/master/export")
    public ResponseEntity<byte[]> exportEquipmentMaster(@RequestParam(defaultValue = "csv") String format) {
        List<EquipmentMasterRow> rows = reportService.getEquipmentMaster();
        String[] headers = {"Serial No.", "Reg No.", "Make", "Model", "Type", "Fuel", "Ownership", "Status",
                "Meter", "Current Reading", "Mfg Year", "Tank Cap. (L)", "Chassis No.", "Engine No.",
                "Financed", "Financer", "Finance From", "Finance To", "Hired From", "Hire Start", "Hire End",
                "Hire Rate", "Rate Unit"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getSerialNumber()), safe(r.getRegistrationNumber()), safe(r.getMake()), safe(r.getModel()),
                safe(r.getEquipmentType()), safe(r.getFuelType()), safe(r.getOwnershipType()), safe(r.getWorkStatus()),
                safe(r.getMeterType()), safe(r.getCurrentMeterReading()), safe(r.getManufactureYear()),
                safe(r.getFuelTankCapacity()), safe(r.getChassisNumber()), safe(r.getEngineNumber()),
                Boolean.TRUE.equals(r.getIsFinanced()) ? "Yes" : "No", safe(r.getFinancerName()),
                safe(r.getFinanceFrom()), safe(r.getFinanceTo()), safe(r.getHiredFrom()),
                safe(r.getHireStartDate()), safe(r.getHireEndDate()), safe(r.getHireRate()), safe(r.getHireRateUnit()),
        }).toList();
        return export("equipment-master", "Equipment Master", headers, data, format);
    }

    @GetMapping("/equipment/fleet-status")
    public ResponseEntity<ApiResponse<List<EquipmentFleetStatusRow>>> getEquipmentFleetStatus() {
        return ResponseEntity.ok(ApiResponse.success("Equipment fleet status fetched",
                reportService.getEquipmentFleetStatus()));
    }

    @GetMapping("/equipment/fleet-status/export")
    public ResponseEntity<byte[]> exportEquipmentFleetStatus(@RequestParam(defaultValue = "csv") String format) {
        List<EquipmentFleetStatusRow> rows = reportService.getEquipmentFleetStatus();
        String[] headers = {"Serial No.", "Reg No.", "Type", "Make", "Model", "Status",
                "Current Reading", "Meter", "Work Order", "Client", "Site"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getSerialNumber()), safe(r.getRegistrationNumber()), safe(r.getEquipmentType()),
                safe(r.getMake()), safe(r.getModel()), safe(r.getWorkStatus()), safe(r.getCurrentMeterReading()),
                safe(r.getMeterType()), safe(r.getWorkOrderNumber()), safe(r.getClientName()), safe(r.getSite()),
        }).toList();
        return export("equipment-fleet-status", "Equipment Fleet Status", headers, data, format);
    }

    @GetMapping("/equipment/fuel-hmr")
    public ResponseEntity<ApiResponse<List<EquipmentFuelHmrRow>>> getEquipmentFuelHmr(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Equipment fuel & HMR fetched",
                reportService.getEquipmentFuelHmr(startDate, endDate)));
    }

    @GetMapping("/equipment/fuel-hmr/export")
    public ResponseEntity<byte[]> exportEquipmentFuelHmr(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<EquipmentFuelHmrRow> rows = reportService.getEquipmentFuelHmr(startDate, endDate);
        String[] headers = {"Serial No.", "Reg No.", "Type", "Meter", "Fills", "Total Litres",
                "Total Fuel Cost", "Opening HMR", "Closing HMR", "Hours Run", "Litres / Hour"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getSerialNumber()), safe(r.getRegistrationNumber()), safe(r.getEquipmentType()),
                safe(r.getMeterType()), safe(r.getFillCount()), safe(r.getTotalLitresFilled()),
                safe(r.getTotalFuelCost()), safe(r.getOpeningHmr()), safe(r.getClosingHmr()),
                safe(r.getTotalHours()), safe(r.getLitresPerHour()),
        }).toList();
        return export("equipment-fuel-hmr", "Equipment Fuel & HMR", headers, data, format);
    }

    @GetMapping("/equipment/breakdowns")
    public ResponseEntity<ApiResponse<List<EquipmentBreakdownRow>>> getEquipmentBreakdowns(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Equipment breakdowns fetched",
                reportService.getEquipmentBreakdowns(startDate, endDate)));
    }

    @GetMapping("/equipment/breakdowns/export")
    public ResponseEntity<byte[]> exportEquipmentBreakdowns(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<EquipmentBreakdownRow> rows = reportService.getEquipmentBreakdowns(startDate, endDate);
        String[] headers = {"Serial No.", "Reg No.", "Type", "Date", "Location", "Reason",
                "Status", "Days Lost", "Reported By", "Work Order"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getSerialNumber()), safe(r.getRegistrationNumber()), safe(r.getEquipmentType()),
                safe(r.getBreakdownDate()), safe(r.getLocation()), safe(r.getReason()), safe(r.getStatus()),
                safe(r.getDaysLost()), safe(r.getReportedBy()), safe(r.getWorkOrderNumber()),
        }).toList();
        return export("equipment-breakdowns", "Equipment Breakdowns", headers, data, format);
    }

    @GetMapping("/equipment/document-expiry")
    public ResponseEntity<ApiResponse<List<EquipmentDocumentExpiryRow>>> getEquipmentDocumentExpiry(
            @RequestParam(defaultValue = "90") int days) {
        return ResponseEntity.ok(ApiResponse.success("Equipment document expiry fetched",
                reportService.getEquipmentDocumentExpiry(days)));
    }

    @GetMapping("/equipment/document-expiry/export")
    public ResponseEntity<byte[]> exportEquipmentDocumentExpiry(
            @RequestParam(defaultValue = "90") int days,
            @RequestParam(defaultValue = "csv") String format) {
        List<EquipmentDocumentExpiryRow> rows = reportService.getEquipmentDocumentExpiry(days);
        String[] headers = {"Serial No.", "Reg No.", "Type", "Document", "Doc No.", "Issue Date",
                "Expiry Date", "Issuer", "Cost", "Paid On", "Days Left", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getSerialNumber()), safe(r.getRegistrationNumber()), safe(r.getEquipmentType()),
                safe(r.getDocumentType()), safe(r.getDocumentNumber()), safe(r.getIssueDate()),
                safe(r.getExpiryDate()), safe(r.getIssuerName()), safe(r.getCost()), safe(r.getPaidOn()),
                safe(r.getDaysLeft()), safe(r.getExpiryStatus()),
        }).toList();
        return export("equipment-document-expiry", "Equipment Document Expiry", headers, data, format);
    }

    @GetMapping("/equipment/maintenance-service")
    public ResponseEntity<ApiResponse<List<EquipmentMaintenanceRow>>> getEquipmentMaintenance(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Equipment maintenance fetched",
                reportService.getEquipmentMaintenance(startDate, endDate)));
    }

    @GetMapping("/equipment/maintenance-service/export")
    public ResponseEntity<byte[]> exportEquipmentMaintenance(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<EquipmentMaintenanceRow> rows = reportService.getEquipmentMaintenance(startDate, endDate);
        String[] headers = {"Serial No.", "Reg No.", "Type", "Service No.", "Service Date", "Completed",
                "Service Type", "Triggered By", "Reason", "Tasks", "Total Cost", "Status", "Vendor",
                "HMR at Service", "Due at HMR", "Downtime (hrs)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getSerialNumber()), safe(r.getRegistrationNumber()), safe(r.getEquipmentType()),
                safe(r.getServiceNumber()), safe(r.getServiceDate()), safe(r.getCompletedDate()),
                safe(r.getServiceType()), safe(r.getTriggeredBy()), safe(r.getReason()), safe(r.getTaskCount()),
                safe(r.getTotalCost()), safe(r.getStatus()), safe(r.getVendorName()), safe(r.getHmrAtService()),
                safe(r.getDueAtHmr()), safe(r.getDowntimeHours()),
        }).toList();
        return export("equipment-maintenance", "Equipment Maintenance & Service", headers, data, format);
    }

    // ══ Work-order POV reports ══════════════════════════════════════════════════

    @GetMapping("/work-orders/register")
    public ResponseEntity<ApiResponse<List<WorkOrderRegisterRow>>> getWorkOrderRegister() {
        return ResponseEntity.ok(ApiResponse.success("Work order register fetched", reportService.getWorkOrderRegister()));
    }

    @GetMapping("/work-orders/register/export")
    public ResponseEntity<byte[]> exportWorkOrderRegister(@RequestParam(defaultValue = "csv") String format) {
        List<WorkOrderRegisterRow> rows = reportService.getWorkOrderRegister();
        String[] headers = {"WO No.", "Client", "Site", "Type", "Status", "Start", "End", "Machines",
                "Mobilization", "Demobilization", "Agreed Amount", "GST %", "Retention %", "TDS %",
                "Billing Cycle (mo)", "Days Left", "Overdue"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getWoNumber()), safe(r.getClientName()), safe(r.getSite()), safe(r.getWorkOrderType()),
                safe(r.getStatus()), safe(r.getStartDate()), safe(r.getEndDate()), safe(r.getMachineCount()),
                safe(r.getMobilizationCharge()), safe(r.getDemobilizationCharge()), safe(r.getAgreedJobAmount()),
                safe(r.getGstPercent()), safe(r.getRetentionPercent()), safe(r.getTdsPercent()),
                safe(r.getBillingCycleMonths()), safe(r.getDaysRemaining()),
                Boolean.TRUE.equals(r.getOverdue()) ? "Yes" : "No",
        }).toList();
        return export("work-order-register", "Work Order Register", headers, data, format);
    }

    @GetMapping("/work-orders/utilization")
    public ResponseEntity<ApiResponse<List<WorkOrderUtilizationRow>>> getWorkOrderUtilization(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Work order utilization fetched",
                reportService.getWorkOrderUtilization(startDate, endDate)));
    }

    @GetMapping("/work-orders/utilization/export")
    public ResponseEntity<byte[]> exportWorkOrderUtilization(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<WorkOrderUtilizationRow> rows = reportService.getWorkOrderUtilization(startDate, endDate);
        String[] headers = {"WO No.", "Client", "Days Logged", "Working Hrs", "Idle Hrs", "Standby Hrs",
                "Breakdown Hrs", "Total Hrs", "Utilization %", "Penalty Threshold (hrs)", "Penalty Breached"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getWoNumber()), safe(r.getClientName()), safe(r.getDaysLogged()),
                safe(r.getWorkingHours()), safe(r.getIdleHours()), safe(r.getStandbyHours()),
                safe(r.getBreakdownHours()), safe(r.getTotalHours()), safe(r.getUtilizationPct()),
                safe(r.getPenaltyThresholdHours()), Boolean.TRUE.equals(r.getPenaltyBreached()) ? "Yes" : "No",
        }).toList();
        return export("work-order-utilization", "Work Order Utilization", headers, data, format);
    }

    @GetMapping("/work-orders/receivables")
    public ResponseEntity<ApiResponse<List<WorkOrderReceivableRow>>> getWorkOrderReceivables() {
        return ResponseEntity.ok(ApiResponse.success("Work order receivables fetched",
                reportService.getWorkOrderReceivables()));
    }

    @GetMapping("/work-orders/receivables/export")
    public ResponseEntity<byte[]> exportWorkOrderReceivables(@RequestParam(defaultValue = "csv") String format) {
        List<WorkOrderReceivableRow> rows = reportService.getWorkOrderReceivables();
        String[] headers = {"WO No.", "Client", "Invoices", "Gross Billed", "Received", "Retention Held",
                "Advances", "Balance Due", "Oldest Due", "Days Overdue", "Aging"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getWoNumber()), safe(r.getClientName()), safe(r.getInvoiceCount()),
                safe(r.getGrossBilled()), safe(r.getTotalReceived()), safe(r.getRetentionHeld()),
                safe(r.getTotalAdvances()), safe(r.getBalanceDue()), safe(r.getOldestUnpaidDueDate()),
                safe(r.getDaysOverdue()), safe(r.getAgingBucket()),
        }).toList();
        return export("work-order-receivables", "Work Order Receivables", headers, data, format);
    }

    @GetMapping("/work-orders/daily-register")
    public ResponseEntity<ApiResponse<List<DailyMachineRegisterRow>>> getDailyMachineRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Daily machine register fetched",
                reportService.getDailyMachineRegister(startDate, endDate)));
    }

    @GetMapping("/work-orders/daily-register/export")
    public ResponseEntity<byte[]> exportDailyMachineRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<DailyMachineRegisterRow> rows = reportService.getDailyMachineRegister(startDate, endDate);
        String[] headers = {"Date", "Machine", "Type", "WO No.", "Client", "Status", "Start HMR", "End HMR",
                "Hours Worked", "Working", "Idle", "Standby", "Breakdown", "Fuel (L)", "Idle Reason"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getLogDate()), safe(r.getMachine()), safe(r.getEquipmentType()), safe(r.getWoNumber()),
                safe(r.getClientName()), safe(r.getStatus()), safe(r.getStartHourMeter()), safe(r.getEndHourMeter()),
                safe(r.getHoursWorked()), safe(r.getWorkingHours()), safe(r.getIdleHours()), safe(r.getStandbyHours()),
                safe(r.getBreakdownHours()), safe(r.getFuelConsumed()), safe(r.getIdleReason()),
        }).toList();
        return export("daily-machine-register", "Daily Machine Register", headers, data, format);
    }

    // ── Vehicle Master ────────────────────────────────────────────────────────

    @GetMapping("/vehicles/master")
    public ResponseEntity<ApiResponse<List<VehicleMasterRow>>> getVehicleMaster() {
        return ResponseEntity.ok(ApiResponse.success("Vehicle master fetched", reportService.getVehicleMaster()));
    }

    @GetMapping("/vehicles/master/export")
    public ResponseEntity<byte[]> exportVehicleMaster(
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) String fuelType,
            @RequestParam(required = false) String ownership,
            @RequestParam(required = false) String iot,
            @RequestParam(required = false) String finance) {
        List<VehicleMasterRow> rows = reportService.getVehicleMaster().stream()
                .filter(r -> matches(status, r.getCurrentStatus()))
                .filter(r -> matches(brand, r.getBrand()))
                .filter(r -> matches(fuelType, r.getFuelType()))
                .filter(r -> matches(ownership, r.getOwnershipType()))
                .filter(r -> matchesBool(iot, r.getIsIot()))
                .filter(r -> matchesBool(finance, r.getIsFinanced()))
                .toList();
        String[] headers = {
                "Vehicle No.", "Brand", "Model", "Type", "Fuel Type", "Ownership", "Status",
                "Capacity (T)", "GVW", "Mfg Year", "Tank Cap. (L)",
                "Chassis No.", "Engine No.",
                "RC No.", "Insurance No.", "Permit No.", "Fitness No.", "PUC No.", "Road Tax Expiry",
                "Financed", "Financer Name", "Finance From", "Finance To", "IoT"
        };
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(),
                safe(r.getBrand()), safe(r.getModel()), safe(r.getVehicleType()),
                safe(r.getFuelType()), safe(r.getOwnershipType()), safe(r.getCurrentStatus()),
                r.getCapacityInTons() != null ? r.getCapacityInTons().toPlainString() : "—",
                r.getGrossVehicleWeight() != null ? r.getGrossVehicleWeight().toPlainString() : "—",
                r.getManufactureYear() != null ? String.valueOf(r.getManufactureYear()) : "—",
                r.getFuelTankCapacity() != null ? r.getFuelTankCapacity().toPlainString() : "—",
                safe(r.getChassisNumber()), safe(r.getEngineNumber()),
                safe(r.getRcNumber()), safe(r.getInsuranceNumber()), safe(r.getPermitNumber()),
                safe(r.getFitnessNumber()), safe(r.getPucNumber()),
                r.getRoadTaxExpiry() != null ? r.getRoadTaxExpiry().toString() : "—",
                Boolean.TRUE.equals(r.getIsFinanced()) ? "Yes" : "No",
                safe(r.getFinancerName()),
                r.getFinanceFrom() != null ? r.getFinanceFrom().toString() : "—",
                r.getFinanceTo() != null ? r.getFinanceTo().toString() : "—",
                Boolean.TRUE.equals(r.getIsIot()) ? "Yes" : "No"
        }).toList();
        long financedCount = rows.stream().filter(r -> Boolean.TRUE.equals(r.getIsFinanced())).count();
        long iotCount = rows.stream().filter(r -> Boolean.TRUE.equals(r.getIsIot())).count();
        List<String[]> withTotals = withTotals(data, headers.length, java.util.Map.of(
                7, sumBd(rows.stream().map(VehicleMasterRow::getCapacityInTons).toList()).toPlainString() + " T",
                8, sumBd(rows.stream().map(VehicleMasterRow::getGrossVehicleWeight).toList()).toPlainString() + " T",
                10, sumBd(rows.stream().map(VehicleMasterRow::getFuelTankCapacity).toList()).toPlainString() + " L",
                19, financedCount + " financed",
                23, iotCount + " IoT"));
        return export("vehicle-master", "Vehicle Master Report", headers, withTotals, format);
    }

    // ── Fleet Status ──────────────────────────────────────────────────────────

    @GetMapping("/vehicles/fleet-status")
    public ResponseEntity<ApiResponse<List<FleetStatusRow>>> getFleetStatus(
            @RequestParam(required = false) @DateTimeFormat(pattern = DATE_FORMAT) LocalDate date) {
        LocalDate reportDate = date != null ? date : TimeUtil.today();
        return ResponseEntity.ok(ApiResponse.success(
                "Fleet status fetched", reportService.getFleetStatus(reportDate)));
    }

    @GetMapping("/vehicles/fleet-utilization")
    public ResponseEntity<ApiResponse<List<FleetUtilizationRow>>> getFleetUtilization(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate start,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate end) {
        return ResponseEntity.ok(ApiResponse.success(
                "Fleet utilization fetched", reportService.getFleetUtilization(start, end)));
    }

    @GetMapping("/vehicles/fleet-status/export")
    public ResponseEntity<byte[]> exportFleetStatus(
            @RequestParam(required = false) @DateTimeFormat(pattern = DATE_FORMAT) LocalDate date,
            @RequestParam(defaultValue = "csv") String format) {
        LocalDate reportDate = date != null ? date : TimeUtil.today();
        List<FleetStatusRow> rows = reportService.getFleetStatus(reportDate);
        String[] headers = {"Vehicle No.", "Tyre Type", "Status"};
        List<String[]> data = rows.stream().map(r -> {
            String statusLabel = "IN_REPAIR".equals(r.getCurrentStatus())
                    ? ("BREAKDOWN".equals(r.getInRepairType()) ? "Breakdown In Repair" : "Maintenance In Repair")
                    : r.getCurrentStatus();
            return new String[]{ r.getRegistrationNumber(), r.getVehicleType(), statusLabel };
        }).toList();

        if ("pdf".equalsIgnoreCase(format)) {
            // Build count summary
            long breakdownInRepair  = rows.stream().filter(r -> "IN_REPAIR".equals(r.getCurrentStatus()) && "BREAKDOWN".equals(r.getInRepairType())).count();
            long maintenanceInRepair = rows.stream().filter(r -> "IN_REPAIR".equals(r.getCurrentStatus()) && !"BREAKDOWN".equals(r.getInRepairType())).count();
            java.util.Map<String, Long> counts = rows.stream()
                    .filter(r -> !"IN_REPAIR".equals(r.getCurrentStatus()))
                    .collect(java.util.stream.Collectors.groupingBy(FleetStatusRow::getCurrentStatus, java.util.stream.Collectors.counting()));
            List<String[]> summary = new java.util.ArrayList<>();
            summary.add(new String[]{"Total Vehicles", String.valueOf(rows.size())});
            for (String s : new String[]{"AVAILABLE", "ASSIGNED", "ON_TRIP", "BREAKDOWN", "ON_LEASE", "OTHER"}) {
                if (counts.containsKey(s)) summary.add(new String[]{s.replace('_', ' '), String.valueOf(counts.get(s))});
            }
            if (breakdownInRepair > 0) summary.add(new String[]{"Breakdown In Repair", String.valueOf(breakdownInRepair)});
            if (maintenanceInRepair > 0) summary.add(new String[]{"Maintenance In Repair", String.valueOf(maintenanceInRepair)});
            byte[] pdf = ReportExportUtil.toPdf(tenantName(), "Fleet Status Report — " + reportDate, summary, headers, data);
            return ReportExportUtil.pdfResponse("fleet-status-" + reportDate, pdf);
        }
        return export("fleet-status-" + reportDate, "Fleet Status Report — " + reportDate, headers, data, format);
    }

    // ── Fuel & Mileage ────────────────────────────────────────────────────────

    @GetMapping("/vehicles/fuel-mileage")
    public ResponseEntity<ApiResponse<List<FuelMileageRow>>> getFuelMileage(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Fuel & mileage fetched", reportService.getFuelMileage(startDate, endDate)));
    }

    @GetMapping("/vehicles/fuel-mileage/export")
    public ResponseEntity<byte[]> exportFuelMileage(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) String vehicle) {
        List<FuelMileageRow> rows = reportService.getFuelMileage(startDate, endDate).stream()
                .filter(r -> matches(vehicle, r.getRegistrationNumber())).toList();
        String[] headers = {"Vehicle No.", "Type", "Fill Ups", "Total Litres", "Total Cost (₹)",
                "Opening KM", "Closing KM", "Total KM", "Mileage (km/L)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(),
                String.valueOf(r.getFillCount()),
                safe(r.getTotalLitresFilled()), safe(r.getTotalFuelCost()),
                safe(r.getOpeningOdometer()), safe(r.getClosingOdometer()),
                safe(r.getTotalKm()), safe(r.getMileageKmPerLitre())
        }).toList();
        int totalFills = rows.stream().mapToInt(FuelMileageRow::getFillCount).sum();
        java.math.BigDecimal totalLitres = sumBd(rows.stream().map(FuelMileageRow::getTotalLitresFilled).toList());
        java.math.BigDecimal totalKm = sumBd(rows.stream().map(FuelMileageRow::getTotalKm).toList());
        String overallMileage = totalLitres.signum() > 0
                ? totalKm.divide(totalLitres, 2, java.math.RoundingMode.HALF_UP).toPlainString()
                : "—";
        List<String[]> withTotals = withTotals(data, headers.length, java.util.Map.of(
                2, String.valueOf(totalFills),
                3, totalLitres.toPlainString(),
                4, sumBd(rows.stream().map(FuelMileageRow::getTotalFuelCost).toList()).toPlainString(),
                7, totalKm.toPlainString(),
                8, overallMileage));
        return export("fuel-mileage-" + startDate + "-" + endDate,
                "Fuel & Mileage — " + startDate + " to " + endDate, headers, withTotals, format);
    }

    // ── Breakdowns ────────────────────────────────────────────────────────────

    @GetMapping("/vehicles/breakdowns")
    public ResponseEntity<ApiResponse<List<BreakdownReportRow>>> getBreakdowns(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Breakdowns fetched", reportService.getBreakdowns(startDate, endDate)));
    }

    @GetMapping("/vehicles/breakdowns/export")
    public ResponseEntity<byte[]> exportBreakdowns(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) String vehicle,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type) {
        List<BreakdownReportRow> rows = reportService.getBreakdowns(startDate, endDate).stream()
                .filter(r -> matches(vehicle, r.getRegistrationNumber()))
                .filter(r -> matches(status, r.getStatus()))
                .filter(r -> matches(type, r.getBreakdownType())).toList();
        String[] headers = {"Vehicle No.", "Type", "Breakdown Date", "Location",
                "Type", "Reason", "Status", "Days Lost", "Reported By"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(),
                r.getBreakdownDate() != null ? r.getBreakdownDate().toLocalDate().toString() : "—",
                safe(r.getLocation()), r.getBreakdownType(), safe(r.getReason()), r.getStatus(),
                r.getDaysLost() != null ? r.getDaysLost().toString() : "Ongoing",
                r.getReportedBy()
        }).toList();
        long totalDaysLost = rows.stream().map(BreakdownReportRow::getDaysLost)
                .filter(java.util.Objects::nonNull).mapToLong(Long::longValue).sum();
        List<String[]> withTotals = withTotals(data, headers.length, java.util.Map.of(
                7, totalDaysLost + " days"));
        return export("breakdowns-" + startDate + "-" + endDate,
                "Breakdown Report — " + startDate + " to " + endDate, headers, withTotals, format);
    }

    // ── Document Expiry ───────────────────────────────────────────────────────

    @GetMapping("/vehicles/document-expiry")
    public ResponseEntity<ApiResponse<List<DocumentExpiryRow>>> getDocumentExpiry(
            @RequestParam(defaultValue = "30") int days) {
        return ResponseEntity.ok(ApiResponse.success(
                "Document expiry fetched", reportService.getDocumentExpiry(days)));
    }

    @GetMapping("/vehicles/document-expiry/export")
    public ResponseEntity<byte[]> exportDocumentExpiry(
            @RequestParam(defaultValue = "30") int days,
            @RequestParam(defaultValue = "csv") String format) {
        List<DocumentExpiryRow> rows = reportService.getDocumentExpiry(days);
        String[] headers = {"Vehicle No.", "Type", "Document", "Document No.",
                "Expiry Date", "Days Left", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(),
                r.getDocumentType(), safe(r.getDocumentNumber()),
                r.getExpiryDate().toString(), String.valueOf(r.getDaysLeft()), r.getExpiryStatus()
        }).toList();
        return export("document-expiry", "Vehicle Document Expiry Report", headers, data, format);
    }

    // ── Maintenance & Service ─────────────────────────────────────────────────

    @GetMapping("/vehicles/maintenance-service")
    public ResponseEntity<ApiResponse<List<MaintenanceServiceRow>>> getMaintenanceService(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Maintenance & service fetched", reportService.getMaintenanceService(startDate, endDate)));
    }

    @GetMapping("/vehicles/maintenance-service/export")
    public ResponseEntity<byte[]> exportMaintenanceService(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) String vehicle,
            @RequestParam(required = false) String triggeredBy,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String technician) {
        List<MaintenanceServiceRow> rows = reportService.getMaintenanceService(startDate, endDate).stream()
                .filter(r -> matches(vehicle, r.getRegistrationNumber()))
                .filter(r -> matches(triggeredBy, r.getTriggeredBy()))
                .filter(r -> matches(status, r.getStatus()))
                .filter(r -> technicianMatches(technician, r.getTechnician()))
                .toList();
        String[] headers = {"Vehicle No.", "Vehicle Type", "Service No.", "Service Date", "Completed Date",
                "Service Type", "Triggered By", "Reported By", "Technician", "Reason", "Tasks",
                "Service Cost (₹)", "Parts Cost (₹)", "Spare Parts", "Total Cost (₹)", "Status", "Vendor",
                "Next Due KM", "Raised At", "Started At", "Completed At", "Duration"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(),
                safe(r.getServiceNumber()),
                r.getServiceDate() != null ? r.getServiceDate().toString() : "—",
                r.getCompletedDate() != null ? r.getCompletedDate().toString() : "—",
                r.getServiceType(), r.getTriggeredBy(), safe(r.getReportedBy()), safe(r.getTechnician()),
                safe(r.getReason()), String.valueOf(r.getTaskCount()),
                safe(r.getServiceCost()), safe(r.getSparePartsCost()), safe(r.getSparePartsList()),
                safe(r.getTotalCost()), r.getStatus(), safe(r.getVendorName()),
                r.getNextServiceDueOdometer() != null ? r.getNextServiceDueOdometer().toString() : "—",
                dt(r.getRaisedAt()), dt(r.getStartedAt()), dt(r.getCompletedAt()), safe(r.getDurationLabel())
        }).toList();
        int totalTasks = rows.stream().mapToInt(MaintenanceServiceRow::getTaskCount).sum();
        List<String[]> withTotals = withTotals(data, headers.length, java.util.Map.of(
                10, String.valueOf(totalTasks),
                11, sumBd(rows.stream().map(MaintenanceServiceRow::getServiceCost).toList()).toPlainString(),
                12, sumBd(rows.stream().map(MaintenanceServiceRow::getSparePartsCost).toList()).toPlainString(),
                14, sumBd(rows.stream().map(MaintenanceServiceRow::getTotalCost).toList()).toPlainString()));
        return export("maintenance-service-" + startDate + "-" + endDate,
                "Maintenance & Service — " + startDate + " to " + endDate, headers, withTotals, format);
    }

    // Technician is a joined "A, B" string — match if any selected name appears in it.
    private boolean technicianMatches(String filter, String value) {
        if (filter == null || filter.isBlank() || "ALL".equals(filter)) return true;
        if (value == null) return false;
        java.util.Set<String> names = java.util.Arrays.stream(value.split(", "))
                .map(String::trim).collect(java.util.stream.Collectors.toSet());
        for (String f : filter.split(",")) {
            if (names.contains(f.trim())) return true;
        }
        return false;
    }

    // ── Attendance Daily Register ─────────────────────────────────────────────────

    @GetMapping("/attendance/daily")
    public ResponseEntity<ApiResponse<List<AttendanceDailyRow>>> getAttendanceDaily(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Attendance daily fetched", reportService.getAttendanceDaily(startDate, endDate)));
    }

    @GetMapping("/attendance/daily/export")
    public ResponseEntity<byte[]> exportAttendanceDaily(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<AttendanceDailyRow> rows = reportService.getAttendanceDaily(startDate, endDate);
        String[] headers = {"Date", "Employee", "Role", "Vehicle", "Type", "Mark In", "Mark Out", "Hours", "Approval", "Leave Type", "Remarks"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getAttendanceDate().toString(), r.getEmployeeName(), r.getRole(),
                leaseVehicleLabel(r), r.getAttendanceType(),
                r.getMarkedAt() != null ? r.getMarkedAt().toLocalTime().toString() : "—",
                r.getMarkedOutAt() != null ? r.getMarkedOutAt().toLocalTime().toString() : "—",
                r.getHoursWorked() != null ? r.getHoursWorked() + " h" : "—",
                r.getApprovalStatus(), safe(r.getLeaveType()), safe(r.getRemarks())
        }).toList();
        return export("attendance-daily-" + startDate + "-" + endDate,
                "Attendance Daily Register — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Attendance Summary ────────────────────────────────────────────────────────

    @GetMapping("/attendance/summary")
    public ResponseEntity<ApiResponse<List<AttendanceSummaryRow>>> getAttendanceSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Attendance summary fetched", reportService.getAttendanceSummary(startDate, endDate)));
    }

    @GetMapping("/attendance/summary/export")
    public ResponseEntity<byte[]> exportAttendanceSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<AttendanceSummaryRow> rows = reportService.getAttendanceSummary(startDate, endDate);
        String[] headers = {"Employee", "Role", "Vehicle", "Present", "Absent", "Leave", "Half Day", "Other", "Total", "Present %"};
        List<String[]> data = new java.util.ArrayList<>(rows.stream().map(r -> new String[]{
                r.getEmployeeName(), r.getRole(), safe(r.getVehicleRegistrationNumber()),
                String.valueOf(r.getPresentDays()), String.valueOf(r.getAbsentDays()),
                String.valueOf(r.getLeaveDays()), String.valueOf(r.getHalfDays()),
                String.valueOf(r.getOtherDays()), String.valueOf(r.getTotalRecords()),
                r.getPresentPercent() + "%"
        }).toList());
        if (!rows.isEmpty()) {
            long present = rows.stream().mapToLong(AttendanceSummaryRow::getPresentDays).sum();
            long total = rows.stream().mapToLong(AttendanceSummaryRow::getTotalRecords).sum();
            data.add(new String[]{
                    "Total", "", "",
                    String.valueOf(present),
                    String.valueOf(rows.stream().mapToLong(AttendanceSummaryRow::getAbsentDays).sum()),
                    String.valueOf(rows.stream().mapToLong(AttendanceSummaryRow::getLeaveDays).sum()),
                    String.valueOf(rows.stream().mapToLong(AttendanceSummaryRow::getHalfDays).sum()),
                    String.valueOf(rows.stream().mapToLong(AttendanceSummaryRow::getOtherDays).sum()),
                    String.valueOf(total),
                    (total > 0 ? Math.round(present * 100.0 / total) : 0) + "%"
            });
        }
        return export("attendance-summary-" + startDate + "-" + endDate,
                "Attendance Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Attendance Role Summary ───────────────────────────────────────────────────

    @GetMapping("/attendance/role-summary")
    public ResponseEntity<ApiResponse<List<AttendanceRoleSummaryRow>>> getAttendanceRoleSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Attendance role summary fetched", reportService.getAttendanceRoleSummary(startDate, endDate)));
    }

    // ── LR Register ──────────────────────────────────────────────────────────────

    @GetMapping("/trips/lr-register")
    public ResponseEntity<ApiResponse<List<LrRegisterRow>>> getLrRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) Long clientId) {
        return ResponseEntity.ok(ApiResponse.success(
                "LR register fetched", reportService.getLrRegister(startDate, endDate, clientId)));
    }

    @GetMapping("/trips/lr-register/export")
    public ResponseEntity<byte[]> exportLrRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) Long clientId,
            @RequestParam(defaultValue = "csv") String format) {
        List<LrRegisterRow> rows = reportService.getLrRegister(startDate, endDate, clientId);
        String[] headers = {"LR No.", "LR Date", "Order No.", "Client", "Vehicle", "Driver", "Cleaner",
                "From City", "From State", "To City", "To State", "Material", "Rate / Qty",
                "Alloc. Wt (kg)", "Loaded Wt (kg)", "Delivered Wt (kg)", "Variance (kg)", "Overloaded",
                "Loaded At", "Delivered At", "E-Way Bill No.", "E-Way Date", "E-Way Valid Upto", "Invoiced", "Status", "Remarks"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getLrNumber(), r.getLrDate().toString(), r.getOrderNumber(), r.getClientName(),
                r.getVehicleRegistrationNumber(), r.getDriverName(), r.getCleanerName(),
                r.getFromCity(), r.getFromState(), r.getToCity(), r.getToState(), r.getMaterialType(),
                rateQty(r.getFreightRate(), r.getFreightRateType()),
                safe(r.getAllocatedWeight()), safe(r.getLoadedWeight()), safe(r.getDeliveredWeight()),
                safe(r.getWeightVariance()), r.getIsOverloaded() != null && r.getIsOverloaded() ? "Yes" : "No",
                r.getLoadedAt() != null ? r.getLoadedAt().toString() : "—",
                r.getDeliveredAt() != null ? r.getDeliveredAt().toString() : "—",
                safe(r.getEwayBillNumber()), r.getEwayBillDate() != null ? r.getEwayBillDate().toString() : "—",
                r.getEwayBillValidUpto() != null ? r.getEwayBillValidUpto().toString() : "—",
                Boolean.TRUE.equals(r.getIsInvoiced()) ? "Yes" : "No",
                r.getLrStatus(), safe(r.getRemarks())
        }).toList();
        if ("pdf".equalsIgnoreCase(format)) {
            Map<String, Long> sc = rows.stream()
                    .collect(Collectors.groupingBy(LrRegisterRow::getLrStatus, Collectors.counting()));
            List<String[]> summary = new java.util.ArrayList<>();
            summary.add(new String[]{"Period", startDate + " to " + endDate});
            summary.add(new String[]{"Total LRs", String.valueOf(rows.size())});
            for (String s : List.of("CREATED", "WEIGHT LOADED", "IN TRANSIT", "DELIVERED", "CANCELLED")) {
                long cnt = sc.getOrDefault(s.replace(' ', '_'), 0L);
                if (cnt > 0) summary.add(new String[]{s, String.valueOf(cnt)});
            }
            byte[] pdf = ReportExportUtil.toPdf(tenantName(), "LR Register — " + startDate + " to " + endDate, summary, headers, data);
            return ReportExportUtil.pdfResponse("lr-register-" + startDate + "-" + endDate, pdf);
        }
        return ReportExportUtil.csvResponse("lr-register-" + startDate + "-" + endDate,
                ReportExportUtil.toCsv(headers, data));
    }

    // ── Weight Discrepancy ────────────────────────────────────────────────────────

    @GetMapping("/trips/weight-discrepancy")
    public ResponseEntity<ApiResponse<List<WeightDiscrepancyRow>>> getWeightDiscrepancy(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Weight discrepancy fetched", reportService.getWeightDiscrepancy(startDate, endDate)));
    }

    @GetMapping("/trips/weight-discrepancy/export")
    public ResponseEntity<byte[]> exportWeightDiscrepancy(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<WeightDiscrepancyRow> rows = reportService.getWeightDiscrepancy(startDate, endDate);
        String[] headers = {"LR No.", "LR Date", "Client", "Vehicle", "From", "To", "Material",
                "Alloc. Wt (kg)", "Loaded Wt (kg)", "Delivered Wt (kg)", "Variance (kg)", "Overloaded", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getLrNumber(), r.getLrDate().toString(), r.getClientName(),
                r.getVehicleRegistrationNumber(), r.getFromCity(), r.getToCity(), r.getMaterialType(),
                safe(r.getAllocatedWeight()), safe(r.getLoadedWeight()), safe(r.getDeliveredWeight()),
                safe(r.getWeightVariance()), r.getIsOverloaded() != null && r.getIsOverloaded() ? "Yes" : "No",
                r.getLrStatus()
        }).toList();
        return export("weight-discrepancy-" + startDate + "-" + endDate,
                "Weight Discrepancy — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Delayed Deliveries ────────────────────────────────────────────────────────

    @GetMapping("/trips/delayed-deliveries")
    public ResponseEntity<ApiResponse<List<DelayedDeliveryRow>>> getDelayedDeliveries(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "3") int thresholdDays) {
        return ResponseEntity.ok(ApiResponse.success(
                "Delayed deliveries fetched", reportService.getDelayedDeliveries(startDate, endDate, thresholdDays)));
    }

    @GetMapping("/trips/delayed-deliveries/export")
    public ResponseEntity<byte[]> exportDelayedDeliveries(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "3") int thresholdDays,
            @RequestParam(defaultValue = "csv") String format) {
        List<DelayedDeliveryRow> rows = reportService.getDelayedDeliveries(startDate, endDate, thresholdDays);
        String[] headers = {"LR No.", "LR Date", "Client", "Vehicle", "Driver", "From", "To", "Material", "Loaded At", "Days in Transit", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getLrNumber(), r.getLrDate().toString(), r.getClientName(),
                r.getVehicleRegistrationNumber(), r.getDriverName(),
                r.getFromCity(), r.getToCity(), r.getMaterialType(),
                r.getLoadedAt().toString(), String.valueOf(r.getDaysInTransit()), r.getLrStatus()
        }).toList();
        return export("delayed-deliveries-" + startDate + "-" + endDate,
                "Delayed Deliveries — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Order Register ────────────────────────────────────────────────────────────

    @GetMapping("/orders/register")
    public ResponseEntity<ApiResponse<List<OrderRegisterRow>>> getOrderRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.success(
                "Order register fetched", reportService.getOrderRegister(startDate, endDate, status)));
    }

    @GetMapping("/orders/register/export")
    public ResponseEntity<byte[]> exportOrderRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "csv") String format) {
        List<OrderRegisterRow> rows = reportService.getOrderRegister(startDate, endDate, status);
        String[] headers = {"Order No.", "Order Date", "Exp. Delivery", "Duration (days)", "Client", "Material",
                "From", "To", "Total Wt (kg)", "Fulfilled Wt (kg)", "Shortfall Wt (kg)", "Short-close Reason",
                "Freight Rate Type", "Freight Rate", "Total Freight", "Status", "Payment Status", "Vehicles"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getOrderNumber(), r.getOrderDate().toString(),
                r.getExpectedDeliveryDate() != null ? r.getExpectedDeliveryDate().toString() : "—",
                r.getDurationDays() != null ? r.getDurationDays() + " days" : "—",
                r.getClientName(), r.getMaterialType(),
                r.getFromCity() + ", " + r.getFromState(), r.getToCity() + ", " + r.getToState(),
                safe(r.getTotalWeight()), safe(r.getTotalWeightFulfilled()),
                r.getShortfallWeight() != null ? safe(r.getShortfallWeight()) : "—",
                r.getShortCloseReason() != null ? r.getShortCloseReason() : "—",
                r.getFreightRateType(), safe(r.getFreightRate()), safe(r.getTotalFreightAmount()),
                r.getOrderStatus(), r.getOrderPaymentStatus(), String.valueOf(r.getVehicleCount())
        }).toList();
        java.util.Map<String, Long> statusCounts = rows.stream()
                .collect(Collectors.groupingBy(OrderRegisterRow::getOrderStatus, Collectors.counting()));
        List<String[]> summary = List.of(
                new String[]{"Total Orders",         String.valueOf(rows.size())},
                new String[]{"Pending",              String.valueOf(statusCounts.getOrDefault("PENDING", 0L))},
                new String[]{"Partially Assigned",   String.valueOf(statusCounts.getOrDefault("PARTIALLY_ASSIGNED", 0L))},
                new String[]{"Fully Assigned",       String.valueOf(statusCounts.getOrDefault("FULLY_ASSIGNED", 0L))},
                new String[]{"In Transit",           String.valueOf(statusCounts.getOrDefault("IN_TRANSIT", 0L))},
                new String[]{"Partially Delivered",  String.valueOf(statusCounts.getOrDefault("PARTIALLY_DELIVERED", 0L))},
                new String[]{"Delivered",            String.valueOf(statusCounts.getOrDefault("DELIVERED", 0L))},
                new String[]{"Completed",            String.valueOf(statusCounts.getOrDefault("COMPLETED", 0L))},
                new String[]{"Cancelled",            String.valueOf(statusCounts.getOrDefault("CANCELLED", 0L))}
        );
        if ("pdf".equalsIgnoreCase(format)) {
            byte[] pdf = ReportExportUtil.toPdf(tenantName(), "Order Register — " + startDate + " to " + endDate, summary, headers, data);
            return ReportExportUtil.pdfResponse("order-register-" + startDate + "-" + endDate, pdf);
        }
        return ReportExportUtil.csvResponse("order-register-" + startDate + "-" + endDate,
                ReportExportUtil.toCsv(headers, data));
    }

    // ── Open Orders ───────────────────────────────────────────────────────────────

    @GetMapping("/orders/open")
    public ResponseEntity<ApiResponse<List<OpenOrderRow>>> getOpenOrders() {
        return ResponseEntity.ok(ApiResponse.success("Open orders fetched", reportService.getOpenOrders()));
    }

    @GetMapping("/orders/open/export")
    public ResponseEntity<byte[]> exportOpenOrders(@RequestParam(defaultValue = "csv") String format) {
        List<OpenOrderRow> rows = reportService.getOpenOrders();
        String[] headers = {"Order No.", "Order Date", "Exp. Delivery", "Client", "Material",
                "From", "To", "Total Wt (kg)", "Fulfilled Wt (kg)", "Pending Wt (kg)", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getOrderNumber(), r.getOrderDate().toString(),
                r.getExpectedDeliveryDate() != null ? r.getExpectedDeliveryDate().toString() : "—",
                r.getClientName(), r.getMaterialType(), r.getFromCity(), r.getToCity(),
                safe(r.getTotalWeight()), safe(r.getTotalWeightFulfilled()), safe(r.getPendingWeight()),
                r.getOrderStatus()
        }).toList();
        return export("open-orders", "Open Orders", headers, data, format);
    }

    // ── Order Client Summary ──────────────────────────────────────────────────────

    @GetMapping("/orders/client-summary")
    public ResponseEntity<ApiResponse<List<OrderClientSummaryRow>>> getOrderClientSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Order client summary fetched", reportService.getOrderClientSummary(startDate, endDate)));
    }

    @GetMapping("/orders/client-summary/export")
    public ResponseEntity<byte[]> exportOrderClientSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<OrderClientSummaryRow> rows = reportService.getOrderClientSummary(startDate, endDate);
        String[] headers = {"Client", "Total Orders", "Completed", "In Progress", "Cancelled",
                "Total Wt (kg)", "Fulfilled Wt (kg)", "Total Freight", "Balance",
                "Billing Pending", "Billing Completed", "Collection", "Pending Value"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getClientName(), String.valueOf(r.getTotalOrders()),
                String.valueOf(r.getCompletedOrders()), String.valueOf(r.getInProgressOrders()),
                String.valueOf(r.getCancelledOrders()),
                safe(r.getTotalWeight()), safe(r.getTotalWeightFulfilled()), safe(r.getTotalFreightAmount()),
                safe(r.getBalance()),
                String.valueOf(r.getBillingPendingOrders()), String.valueOf(r.getBillingCompletedOrders()),
                safe(r.getCollection()), safe(r.getPendingValue())
        }).toList();
        return export("order-client-summary-" + startDate + "-" + endDate,
                "Order Client Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Overdue Orders ────────────────────────────────────────────────────────────

    @GetMapping("/orders/overdue")
    public ResponseEntity<ApiResponse<List<OverdueOrderRow>>> getOverdueOrders(
            @RequestParam(defaultValue = "1") int thresholdDays) {
        return ResponseEntity.ok(ApiResponse.success(
                "Overdue orders fetched", reportService.getOverdueOrders(thresholdDays)));
    }

    @GetMapping("/orders/overdue/export")
    public ResponseEntity<byte[]> exportOverdueOrders(
            @RequestParam(defaultValue = "1") int thresholdDays,
            @RequestParam(defaultValue = "csv") String format) {
        List<OverdueOrderRow> rows = reportService.getOverdueOrders(thresholdDays);
        String[] headers = {"Order No.", "Order Date", "Exp. Delivery", "Days Overdue",
                "Client", "Material", "From", "To", "Total Wt (kg)", "Fulfilled Wt (kg)", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getOrderNumber(), r.getOrderDate().toString(),
                r.getExpectedDeliveryDate().toString(), String.valueOf(r.getDaysOverdue()),
                r.getClientName(), r.getMaterialType(), r.getFromCity(), r.getToCity(),
                safe(r.getTotalWeight()), safe(r.getTotalWeightFulfilled()), r.getOrderStatus()
        }).toList();
        return export("overdue-orders", "Overdue Orders", headers, data, format);
    }

    // ── Weight Fulfillment ────────────────────────────────────────────────────────

    @GetMapping("/orders/weight-fulfillment")
    public ResponseEntity<ApiResponse<List<WeightFulfillmentRow>>> getWeightFulfillment(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Weight fulfillment fetched", reportService.getWeightFulfillment(startDate, endDate)));
    }

    @GetMapping("/orders/weight-fulfillment/export")
    public ResponseEntity<byte[]> exportWeightFulfillment(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<WeightFulfillmentRow> rows = reportService.getWeightFulfillment(startDate, endDate);
        String[] headers = {"Order No.", "Order Date", "Client", "Material", "From", "To",
                "Total Wt (kg)", "Fulfilled Wt (kg)", "Pending Wt (kg)", "Fulfillment %", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getOrderNumber(), r.getOrderDate().toString(), r.getClientName(),
                r.getMaterialType(), r.getFromCity(), r.getToCity(),
                safe(r.getTotalWeight()), safe(r.getTotalWeightFulfilled()),
                safe(r.getPendingWeight()), r.getFulfillmentPercent() + "%", r.getOrderStatus()
        }).toList();
        return export("weight-fulfillment-" + startDate + "-" + endDate,
                "Weight Fulfillment — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Route-wise Order Summary ──────────────────────────────────────────────────

    @GetMapping("/orders/route-summary")
    public ResponseEntity<ApiResponse<List<OrderRouteSummaryRow>>> getOrderRouteSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Order route summary fetched", reportService.getOrderRouteSummary(startDate, endDate)));
    }

    @GetMapping("/orders/route-summary/export")
    public ResponseEntity<byte[]> exportOrderRouteSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<OrderRouteSummaryRow> rows = reportService.getOrderRouteSummary(startDate, endDate);
        String[] headers = {"From City", "From State", "To City", "To State",
                "Total Orders", "Completed", "Total Wt (kg)", "Fulfilled Wt (kg)", "Total Freight"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getFromCity(), r.getFromState(), r.getToCity(), r.getToState(),
                String.valueOf(r.getTotalOrders()), String.valueOf(r.getCompletedOrders()),
                safe(r.getTotalWeight()), safe(r.getTotalWeightFulfilled()), safe(r.getTotalFreightAmount())
        }).toList();
        return export("order-route-summary-" + startDate + "-" + endDate,
                "Order Route Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Order Payment Status ──────────────────────────────────────────────────────

    @GetMapping("/orders/payment-status")
    public ResponseEntity<ApiResponse<List<OrderPaymentStatusRow>>> getOrderPaymentStatus(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) String paymentStatus) {
        return ResponseEntity.ok(ApiResponse.success(
                "Order payment status fetched", reportService.getOrderPaymentStatus(startDate, endDate, paymentStatus)));
    }

    @GetMapping("/orders/payment-status/export")
    public ResponseEntity<byte[]> exportOrderPaymentStatus(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) String paymentStatus,
            @RequestParam(defaultValue = "csv") String format) {
        List<OrderPaymentStatusRow> rows = reportService.getOrderPaymentStatus(startDate, endDate, paymentStatus);
        String[] headers = {"Order No.", "Order Date", "Client", "Total Freight", "Order Status", "Payment Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getOrderNumber(), r.getOrderDate().toString(), r.getClientName(),
                safe(r.getTotalFreightAmount()), r.getOrderStatus(), r.getOrderPaymentStatus()
        }).toList();
        return export("order-payment-status-" + startDate + "-" + endDate,
                "Order Payment Status — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Vehicle Trip Summary ──────────────────────────────────────────────────────

    @GetMapping("/trips/vehicle-summary")
    public ResponseEntity<ApiResponse<List<VehicleTripSummaryRow>>> getVehicleTripSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Vehicle trip summary fetched", reportService.getVehicleTripSummary(startDate, endDate)));
    }

    @GetMapping("/trips/vehicle-summary/export")
    public ResponseEntity<byte[]> exportVehicleTripSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<VehicleTripSummaryRow> rows = reportService.getVehicleTripSummary(startDate, endDate);
        String[] headers = {"Vehicle No.", "Type", "Total Trips", "Completed", "In Transit", "Cancelled",
                "Total Alloc. Wt (kg)", "Total Loaded Wt (kg)", "Total Delivered Wt (kg)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(),
                String.valueOf(r.getTotalTrips()), String.valueOf(r.getCompletedTrips()),
                String.valueOf(r.getInTransitTrips()), String.valueOf(r.getCancelledTrips()),
                safe(r.getTotalAllocatedWeight()), safe(r.getTotalLoadedWeight()), safe(r.getTotalDeliveredWeight())
        }).toList();
        return export("vehicle-trip-summary-" + startDate + "-" + endDate,
                "Vehicle Trip Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Client Trip Summary ───────────────────────────────────────────────────────

    @GetMapping("/trips/client-summary")
    public ResponseEntity<ApiResponse<List<ClientTripSummaryRow>>> getClientTripSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) TripScope scope) {
        return ResponseEntity.ok(ApiResponse.success(
                "Client trip summary fetched", reportService.getClientTripSummary(startDate, endDate, scope)));
    }

    @GetMapping("/trips/client-summary/export")
    public ResponseEntity<byte[]> exportClientTripSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) TripScope scope,
            @RequestParam(defaultValue = "csv") String format) {
        List<ClientTripSummaryRow> rows = reportService.getClientTripSummary(startDate, endDate, scope);
        String[] headers = {"Client", "Total Trips", "Completed", "In Transit", "Cancelled",
                "Invoices Completed", "Invoices Pending",
                "Total Alloc. Wt (kg)", "Total Loaded Wt (kg)", "Total Delivered Wt (kg)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getClientName(),
                String.valueOf(r.getTotalTrips()), String.valueOf(r.getCompletedTrips()),
                String.valueOf(r.getInTransitTrips()), String.valueOf(r.getCancelledTrips()),
                String.valueOf(r.getCompletedInvoiceCount()), String.valueOf(r.getPendingInvoiceCount()),
                safe(r.getTotalAllocatedWeight()), safe(r.getTotalLoadedWeight()), safe(r.getTotalDeliveredWeight())
        }).toList();
        return export("client-trip-summary-" + startDate + "-" + endDate,
                "Client Trip Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Invoice Register ──────────────────────────────────────────────────────

    @GetMapping("/invoices/register")
    public ResponseEntity<ApiResponse<List<InvoiceRegisterRow>>> getInvoiceRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.success(
                "Invoice register fetched", reportService.getInvoiceRegister(startDate, endDate, status)));
    }

    @GetMapping("/invoices/register/export")
    public ResponseEntity<byte[]> exportInvoiceRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "csv") String format) {
        List<InvoiceRegisterRow> rows = reportService.getInvoiceRegister(startDate, endDate, status);
        String[] headers = {"Invoice No.", "Invoice Date", "Due Date", "Client", "Subtotal",
                "Tax", "Total", "Paid", "Balance Due", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getInvoiceNumber(), safe(r.getInvoiceDate()), safe(r.getDueDate()),
                r.getClientName(), safe(r.getSubtotal()), safe(r.getTaxAmount()),
                safe(r.getTotalAmount()), safe(r.getAmountPaid()), safe(r.getBalanceDue()),
                r.getInvoiceStatus()
        }).toList();
        return export("invoice-register-" + startDate + "-" + endDate,
                "Invoice Register — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Outstanding Invoices ──────────────────────────────────────────────────

    @GetMapping("/invoices/outstanding")
    public ResponseEntity<ApiResponse<List<OutstandingInvoiceRow>>> getOutstandingInvoices() {
        return ResponseEntity.ok(ApiResponse.success(
                "Outstanding invoices fetched", reportService.getOutstandingInvoices()));
    }

    @GetMapping("/invoices/outstanding/export")
    public ResponseEntity<byte[]> exportOutstandingInvoices(
            @RequestParam(defaultValue = "csv") String format) {
        List<OutstandingInvoiceRow> rows = reportService.getOutstandingInvoices();
        String[] headers = {"Invoice No.", "Invoice Date", "Due Date", "Client",
                "Total", "Paid", "Balance Due", "Status", "Days Overdue"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getInvoiceNumber(), safe(r.getInvoiceDate()), safe(r.getDueDate()),
                r.getClientName(), safe(r.getTotalAmount()), safe(r.getAmountPaid()),
                safe(r.getBalanceDue()), r.getInvoiceStatus(),
                r.getDaysOverdue() != null ? r.getDaysOverdue() + " days" : "—"
        }).toList();
        return export("outstanding-invoices", "Outstanding Invoices", headers, data, format);
    }

    // ── Invoice Aging ─────────────────────────────────────────────────────────

    @GetMapping("/invoices/aging")
    public ResponseEntity<ApiResponse<List<InvoiceAgingRow>>> getInvoiceAging() {
        return ResponseEntity.ok(ApiResponse.success(
                "Invoice aging fetched", reportService.getInvoiceAging()));
    }

    @GetMapping("/invoices/aging/export")
    public ResponseEntity<byte[]> exportInvoiceAging(
            @RequestParam(defaultValue = "csv") String format) {
        List<InvoiceAgingRow> rows = reportService.getInvoiceAging();
        String[] headers = {"Invoice No.", "Invoice Date", "Due Date", "Client",
                "Balance Due", "Days Overdue", "Aging Bucket"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getInvoiceNumber(), safe(r.getInvoiceDate()), safe(r.getDueDate()),
                r.getClientName(), safe(r.getBalanceDue()),
                r.getDaysOverdue() + " days", r.getAgingBucket()
        }).toList();
        return export("invoice-aging", "Invoice Aging Report", headers, data, format);
    }

    // ── Collections ───────────────────────────────────────────────────────────

    @GetMapping("/invoices/collections")
    public ResponseEntity<ApiResponse<List<CollectionRow>>> getCollections(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Collections fetched", reportService.getCollections(startDate, endDate)));
    }

    @GetMapping("/invoices/collections/export")
    public ResponseEntity<byte[]> exportCollections(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<CollectionRow> rows = reportService.getCollections(startDate, endDate);
        String[] headers = {"Payment Date", "Invoice No.", "Client", "Amount", "Mode", "Reference", "Remarks"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getPaymentDate()), r.getInvoiceNumber(), r.getClientName(),
                safe(r.getAmount()), r.getPaymentMode(),
                safe(r.getReferenceNumber()), safe(r.getRemarks())
        }).toList();
        return export("collections-" + startDate + "-" + endDate,
                "Collections — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Credit Note Register ──────────────────────────────────────────────────

    @GetMapping("/invoices/credit-notes")
    public ResponseEntity<ApiResponse<List<CreditNoteRegisterRow>>> getCreditNoteRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Credit notes fetched", reportService.getCreditNoteRegister(startDate, endDate)));
    }

    @GetMapping("/invoices/credit-notes/export")
    public ResponseEntity<byte[]> exportCreditNoteRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<CreditNoteRegisterRow> rows = reportService.getCreditNoteRegister(startDate, endDate);
        String[] headers = {"Credit Note No.", "Date", "Client", "Linked Invoice", "Amount", "Reason", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getCreditNoteNumber(), safe(r.getCreditNoteDate()), r.getClientName(),
                safe(r.getLinkedInvoiceNumber()), safe(r.getAmount()),
                r.getReason(), r.getCreditNoteStatus()
        }).toList();
        return export("credit-notes-" + startDate + "-" + endDate,
                "Credit Note Register — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Trip Expenses ─────────────────────────────────────────────────────────

    @GetMapping("/expenses/trips")
    public ResponseEntity<ApiResponse<List<TripExpenseReportRow>>> getTripExpenses(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Trip expenses fetched", reportService.getTripExpenses(startDate, endDate)));
    }

    @GetMapping("/expenses/trips/export")
    public ResponseEntity<byte[]> exportTripExpenses(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<TripExpenseReportRow> rows = reportService.getTripExpenses(startDate, endDate);
        String[] headers = {"LR No.", "LR Date", "Vehicle", "Driver", "Cleaner", "From", "To",
                "Advance", "Driver Batta", "Cleaner Batta", "Mamulu", "Other Expenses", "Total", "Settlement", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getLrNumber(), safe(r.getLrDate()), r.getVehicleNumber(),
                r.getDriverName(), r.getCleanerName(), r.getFromCity(), r.getToCity(),
                safe(r.getAdvanceAmount()), safe(r.getDriverBatta()), safe(r.getCleanerBatta()),
                safe(r.getTripMamulu()), safe(r.getItemsTotal()), safe(r.getTotalExpense()),
                safe(r.getSettlementAmount()), r.getStatus()
        }).toList();
        return export("trip-expenses-" + startDate + "-" + endDate,
                "Trip Expenses — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Fuel Cost Summary ─────────────────────────────────────────────────────

    @GetMapping("/expenses/fuel")
    public ResponseEntity<ApiResponse<List<FuelCostRow>>> getFuelCostSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Fuel cost summary fetched", reportService.getFuelCostSummary(startDate, endDate)));
    }

    @GetMapping("/expenses/fuel/export")
    public ResponseEntity<byte[]> exportFuelCostSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<FuelCostRow> rows = reportService.getFuelCostSummary(startDate, endDate);
        String[] headers = {"Vehicle", "Type", "Total Fills", "Total Litres", "Total Cost"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(),
                String.valueOf(r.getTotalFills()), safe(r.getTotalLitres()), safe(r.getTotalCost())
        }).toList();
        return export("fuel-cost-" + startDate + "-" + endDate,
                "Fuel Cost Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Maintenance Cost Summary ──────────────────────────────────────────────

    @GetMapping("/expenses/maintenance")
    public ResponseEntity<ApiResponse<List<MaintenanceCostRow>>> getMaintenanceCostSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Maintenance cost summary fetched", reportService.getMaintenanceCostSummary(startDate, endDate)));
    }

    @GetMapping("/expenses/maintenance/export")
    public ResponseEntity<byte[]> exportMaintenanceCostSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<MaintenanceCostRow> rows = reportService.getMaintenanceCostSummary(startDate, endDate);
        String[] headers = {"Vehicle", "Type", "Total Services", "Service Cost (₹)", "Parts Cost (₹)", "Total Cost (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(),
                String.valueOf(r.getTotalServices()),
                safe(r.getServiceCost()), safe(r.getSparePartsCost()), safe(r.getTotalCost())
        }).toList();
        return export("maintenance-cost-" + startDate + "-" + endDate,
                "Maintenance Cost Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Tyre Cost Summary ─────────────────────────────────────────────────────

    @GetMapping("/expenses/tyres")
    public ResponseEntity<ApiResponse<List<TyreCostRow>>> getTyreCostSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Tyre cost summary fetched", reportService.getTyreCostSummary(startDate, endDate)));
    }

    @GetMapping("/expenses/tyres/export")
    public ResponseEntity<byte[]> exportTyreCostSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<TyreCostRow> rows = reportService.getTyreCostSummary(startDate, endDate);
        String[] headers = {"Vehicle", "Type", "Tyres Purchased", "Purchase Cost (₹)", "Retreading Cost (₹) *Lifetime", "Total Cost (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(),
                String.valueOf(r.getTyreCount()),
                safe(r.getPurchaseCost()), safe(r.getRetreadingCost()), safe(r.getTotalCost())
        }).toList();
        return export("tyre-cost-" + startDate + "-" + endDate,
                "Tyre Cost Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Vehicle Salary Expense ────────────────────────────────────────────────

    @GetMapping("/expenses/vehicle-salary")
    public ResponseEntity<ApiResponse<List<VehicleSalaryDayRow>>> getVehicleSalaryExpense(
            @RequestParam Long vehicleId,
            @RequestParam int year,
            @RequestParam int month) {
        return ResponseEntity.ok(ApiResponse.success("Vehicle salary expense fetched",
                reportService.getVehicleSalaryExpense(vehicleId, year, month)));
    }

    @GetMapping("/expenses/vehicle-salary/export")
    public ResponseEntity<byte[]> exportVehicleSalaryExpense(
            @RequestParam Long vehicleId,
            @RequestParam int year,
            @RequestParam int month,
            @RequestParam(defaultValue = "csv") String format) {
        List<VehicleSalaryDayRow> rows = reportService.getVehicleSalaryExpense(vehicleId, year, month);
        String[] headers = {"Day", "Date", "Driver", "Driver Role", "Daily Rate (₹)", "Extra Pay (₹)", "Driver Total (₹)",
                "Cleaner", "Cleaner Role", "Daily Rate (₹)", "Extra Pay (₹)", "Cleaner Total (₹)", "Day Total (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                String.valueOf(r.getDay()), r.getDate().toString(),
                r.getDriverName() != null ? r.getDriverName() : "—",
                r.getDriverRole() != null ? r.getDriverRole() : "—",
                safe(r.getDriverDailyRate()), safe(r.getDriverExtraPay()), safe(r.getDriverTotal()),
                r.getCleanerName() != null ? r.getCleanerName() : "—",
                r.getCleanerRole() != null ? r.getCleanerRole() : "—",
                safe(r.getCleanerDailyRate()), safe(r.getCleanerExtraPay()), safe(r.getCleanerTotal()),
                safe(r.getDayTotal())
        }).toList();
        return export("vehicle-salary-" + year + "-" + month,
                "Vehicle Salary Expense — " + year + "/" + month, headers, data, format);
    }

    // ── Driver Performance ────────────────────────────────────────────────────

    @GetMapping("/staff/drivers")
    public ResponseEntity<ApiResponse<List<DriverPerformanceRow>>> getDriverPerformance(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Driver performance fetched", reportService.getDriverPerformance(startDate, endDate)));
    }

    @GetMapping("/staff/drivers/export")
    public ResponseEntity<byte[]> exportDriverPerformance(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<DriverPerformanceRow> rows = reportService.getDriverPerformance(startDate, endDate);
        String[] headers = {"Driver", "Total Trips", "Total Weight (T)", "Delivered", "On Time", "On-Time %", "Present Days", "Attendance Days", "Attendance %"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getDriverName(), String.valueOf(r.getTotalTrips()), safe(r.getTotalWeight()),
                String.valueOf(r.getDeliveredTrips()), String.valueOf(r.getOnTimeDeliveries()),
                safe(r.getOnTimePct()), String.valueOf(r.getPresentDays()),
                String.valueOf(r.getTotalAttendanceDays()), safe(r.getAttendancePct())
        }).toList();
        return export("driver-performance-" + startDate + "-" + endDate,
                "Driver Performance — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Cleaner Performance ───────────────────────────────────────────────────

    @GetMapping("/staff/cleaners")
    public ResponseEntity<ApiResponse<List<CleanerPerformanceRow>>> getCleanerPerformance(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Cleaner performance fetched", reportService.getCleanerPerformance(startDate, endDate)));
    }

    @GetMapping("/staff/cleaners/export")
    public ResponseEntity<byte[]> exportCleanerPerformance(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<CleanerPerformanceRow> rows = reportService.getCleanerPerformance(startDate, endDate);
        String[] headers = {"Cleaner", "Total Trips", "Total Weight (T)", "Present Days", "Attendance Days", "Attendance %"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getCleanerName(), String.valueOf(r.getTotalTrips()), safe(r.getTotalWeight()),
                String.valueOf(r.getPresentDays()), String.valueOf(r.getTotalAttendanceDays()),
                safe(r.getAttendancePct())
        }).toList();
        return export("cleaner-performance-" + startDate + "-" + endDate,
                "Cleaner Performance — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Technician Performance ────────────────────────────────────────────────

    @GetMapping("/staff/technicians")
    public ResponseEntity<ApiResponse<List<TechnicianPerformanceRow>>> getTechnicianPerformance(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Technician performance fetched", reportService.getTechnicianPerformance(startDate, endDate)));
    }

    @GetMapping("/staff/technicians/export")
    public ResponseEntity<byte[]> exportTechnicianPerformance(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<TechnicianPerformanceRow> rows = reportService.getTechnicianPerformance(startDate, endDate);
        String[] headers = {"Technician", "Designation", "Tasks Assigned", "Completed", "Tech Closed", "In Progress", "Services", "Avg Duration (min)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getTechnicianName(), r.getDesignation(),
                String.valueOf(r.getTasksAssigned()), String.valueOf(r.getTasksCompleted()),
                String.valueOf(r.getTasksTechnicianClosed()), String.valueOf(r.getTasksInProgress()),
                String.valueOf(r.getServicesWorkedOn()),
                r.getAvgDurationMinutes() != null ? r.getAvgDurationMinutes().toPlainString() : "—"
        }).toList();
        return export("technician-performance-" + startDate + "-" + endDate,
                "Technician Performance — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Staff Directory ────────────────────────────────────────────────────────

    @GetMapping("/staff/directory")
    public ResponseEntity<ApiResponse<List<StaffDirectoryRow>>> getStaffDirectory() {
        return ResponseEntity.ok(ApiResponse.success(
                "Staff directory fetched", reportService.getStaffDirectory()));
    }

    @GetMapping("/staff/directory/export")
    public ResponseEntity<byte[]> exportStaffDirectory(
            @RequestParam(defaultValue = "csv") String format) {
        List<StaffDirectoryRow> rows = reportService.getStaffDirectory();
        String[] headers = {
                "Name", "Staff No.", "Role", "Designation", "Employment Type", "Status",
                "Phone", "Date of Birth", "Joining Date",
                "Address", "City", "State", "Pincode",
                "Emergency Contact", "Emergency Phone",
                "Bank Name", "Bank Branch", "Account Holder", "Account Number", "IFSC Code",
                "Aadhaar Number", "Aadhaar Name", "PAN Number",
                "License Number", "License Expiry",
                "Nominee Name", "Nominee Relation", "Nominee DOB", "Nominee Aadhaar",
                "Salary Type", "Monthly Salary", "Allowed Off Days", "Skip Calendar",
                "Vehicles Access", "Equipment Access", "Leases Access",
                "Profile Photo"
        };
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getName()), safe(r.getStaffNo()), safe(r.getRole()), safe(r.getDesignation()),
                safe(r.getEmploymentType()), safe(r.getStatus()),
                safe(r.getPhone()), safe(r.getDateOfBirth()), safe(r.getJoiningDate()),
                safe(r.getAddress()), safe(r.getCity()), safe(r.getState()), safe(r.getPincode()),
                safe(r.getEmergencyContactName()), safe(r.getEmergencyContactPhone()),
                safe(r.getBankName()), safe(r.getBankBranchName()), safe(r.getAccountHolderName()),
                safe(r.getAccountNumber()), safe(r.getIfscCode()),
                safe(r.getAadharNumber()), safe(r.getAadharName()), safe(r.getPanNumber()),
                safe(r.getLicenseNumber()), safe(r.getLicenseExpiryDate()),
                safe(r.getNomineeName()), safe(r.getNomineeRelation()), safe(r.getNomineeDateOfBirth()),
                safe(r.getNomineeAadharNumber()),
                safe(r.getSalaryType()), safe(r.getMonthlySalary()), safe(r.getAllowedOffDays()),
                safe(r.getSkipCalendar()),
                safe(r.getCanAccessVehicles()), safe(r.getCanAccessEquipment()), safe(r.getCanAccessLeases()),
                safe(r.getProfilePhotoUrl())
        }).toList();
        return export("staff-directory", "Staff Directory", headers, data, format);
    }

    // ── Role-wise Staff Statistics ───────────────────────────────────────────────

    @GetMapping("/staff/role-stats")
    public ResponseEntity<ApiResponse<StaffRoleStatsResponse>> getStaffRoleStats() {
        return ResponseEntity.ok(ApiResponse.success(
                "Staff role statistics fetched", reportService.getStaffRoleStats()));
    }

    @GetMapping("/staff/role-stats/export")
    public ResponseEntity<byte[]> exportStaffRoleStats(
            @RequestParam(defaultValue = "csv") String format) {
        StaffRoleStatsResponse res = reportService.getStaffRoleStats();
        String[] headers = {"Role", "Added (" + res.getCurrentMonthLabel() + ")",
                "Deactivated (" + res.getCurrentMonthLabel() + ")",
                "Total (" + res.getPreviousMonthLabel() + ")"};
        List<String[]> data = res.getRoleStats().stream().map(r -> new String[]{
                r.getRole(), String.valueOf(r.getAddedThisMonth()),
                String.valueOf(r.getDeactivatedThisMonth()), String.valueOf(r.getTotalPreviousMonth())
        }).toList();
        return export("staff-role-stats", "Staff Role Statistics", headers, data, format);
    }

    // ── Document Cost Summary ─────────────────────────────────────────────────

    @GetMapping("/expenses/documents")
    public ResponseEntity<ApiResponse<List<DocumentCostRow>>> getDocumentCostSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Document cost summary fetched", reportService.getDocumentCostSummary(startDate, endDate)));
    }

    @GetMapping("/expenses/documents/export")
    public ResponseEntity<byte[]> exportDocumentCostSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<DocumentCostRow> rows = reportService.getDocumentCostSummary(startDate, endDate);
        String[] headers = {"Vehicle", "Type", "Document Type", "Document No.", "Issuer", "Paid On", "Cost (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(), r.getDocumentTypeName(),
                safe(r.getDocumentNumber()), safe(r.getIssuerName()),
                safe(r.getPaidOn()), safe(r.getCost())
        }).toList();
        return export("document-cost-" + startDate + "-" + endDate,
                "Document Cost Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── P&L Summary ───────────────────────────────────────────────────────────

    @GetMapping("/pnl/summary")
    public ResponseEntity<ApiResponse<PnlSummaryRow>> getPnlSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "P&L summary fetched", reportService.getPnlSummary(startDate, endDate)));
    }

    @GetMapping("/pnl/summary/export")
    public ResponseEntity<byte[]> exportPnlSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        PnlSummaryRow r = reportService.getPnlSummary(startDate, endDate);
        String[] headers = {"Metric", "Amount (₹)"};
        List<String[]> data = List.of(
                new String[]{"Total Invoiced", safe(r.getTotalInvoiced())},
                new String[]{"Total Collected", safe(r.getTotalCollected())},
                new String[]{"Balance Due", safe(r.getBalanceDue())},
                new String[]{"Trip Expenses", safe(r.getTripExpenses())},
                new String[]{"Fuel Expenses", safe(r.getFuelExpenses())},
                new String[]{"Maintenance Expenses", safe(r.getMaintenanceExpenses())},
                new String[]{"Tyre Expenses", safe(r.getTyreExpenses())},
                new String[]{"Document Expenses", safe(r.getDocumentExpenses())},
                new String[]{"Total Expenses", safe(r.getTotalExpenses())},
                new String[]{"Gross P&L", safe(r.getGrossPnl())},
                new String[]{"Net P&L", safe(r.getNetPnl())}
        );
        return export("pnl-summary-" + startDate + "-" + endDate,
                "P&L Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── P&L Per Client ────────────────────────────────────────────────────────

    @GetMapping("/pnl/clients")
    public ResponseEntity<ApiResponse<List<ClientPnlRow>>> getClientPnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Client P&L fetched", reportService.getClientPnl(startDate, endDate)));
    }

    @GetMapping("/pnl/clients/export")
    public ResponseEntity<byte[]> exportClientPnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<ClientPnlRow> rows = reportService.getClientPnl(startDate, endDate);
        String[] headers = {"Client", "Total Invoiced (₹)", "Collected (₹)", "Balance Due (₹)", "Trip Expenses (₹)", "Net P&L (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getClientName(), safe(r.getTotalInvoiced()), safe(r.getTotalCollected()),
                safe(r.getBalanceDue()), safe(r.getTripExpenses()), safe(r.getNetPnl())
        }).toList();
        return export("client-pnl-" + startDate + "-" + endDate,
                "P&L Per Client — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── P&L Per Vehicle ───────────────────────────────────────────────────────

    @GetMapping("/pnl/vehicles")
    public ResponseEntity<ApiResponse<List<VehiclePnlRow>>> getVehiclePnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Vehicle P&L fetched", reportService.getVehiclePnl(startDate, endDate)));
    }

    @GetMapping("/pnl/vehicles/export")
    public ResponseEntity<byte[]> exportVehiclePnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<VehiclePnlRow> rows = reportService.getVehiclePnl(startDate, endDate);
        String[] headers = {"Vehicle", "Type", "Revenue (₹)", "Trip Exp (₹)", "Fuel (₹)", "Maintenance (₹)", "Tyres (₹)", "Documents (₹)", "Total Exp (₹)", "Net P&L (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(), safe(r.getRevenue()),
                safe(r.getTripExpenses()), safe(r.getFuelCost()), safe(r.getMaintenanceCost()),
                safe(r.getTyreCost()), safe(r.getDocumentCost()), safe(r.getTotalExpenses()), safe(r.getNetPnl())
        }).toList();
        return export("vehicle-pnl-" + startDate + "-" + endDate,
                "P&L Per Vehicle — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── P&L Per Client × Vehicle ──────────────────────────────────────────────

    @GetMapping("/pnl/client-vehicle")
    public ResponseEntity<ApiResponse<List<ClientVehiclePnlRow>>> getClientVehiclePnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Client×Vehicle P&L fetched", reportService.getClientVehiclePnl(startDate, endDate)));
    }

    @GetMapping("/pnl/client-vehicle/export")
    public ResponseEntity<byte[]> exportClientVehiclePnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<ClientVehiclePnlRow> rows = reportService.getClientVehiclePnl(startDate, endDate);
        String[] headers = {"Client", "Vehicle", "Type", "Trips", "Revenue (₹)", "Trip Expenses (₹)", "Net P&L (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getClientName(), r.getRegistrationNumber(), r.getVehicleType(),
                String.valueOf(r.getTotalTrips()), safe(r.getRevenue()),
                safe(r.getTripExpenses()), safe(r.getNetPnl())
        }).toList();
        return export("client-vehicle-pnl-" + startDate + "-" + endDate,
                "P&L Per Client × Vehicle — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── P&L Per Trip ──────────────────────────────────────────────────────────

    @GetMapping("/pnl/trips")
    public ResponseEntity<ApiResponse<List<TripPnlRow>>> getTripPnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Trip P&L fetched", reportService.getTripPnl(startDate, endDate)));
    }

    @GetMapping("/pnl/trips/export")
    public ResponseEntity<byte[]> exportTripPnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<TripPnlRow> rows = reportService.getTripPnl(startDate, endDate);
        String[] headers = {"LR No.", "LR Date", "Vehicle", "Client", "From", "To", "Revenue (₹)", "Trip Exp (₹)", "Net P&L (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getLrNumber(), safe(r.getLrDate()), r.getRegistrationNumber(),
                r.getClientName(), r.getFromCity(), r.getToCity(),
                safe(r.getRevenue()), safe(r.getTripExpenses()), safe(r.getNetPnl())
        }).toList();
        return export("trip-pnl-" + startDate + "-" + endDate,
                "P&L Per Trip — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── P&L Per Route ─────────────────────────────────────────────────────────

    @GetMapping("/pnl/routes")
    public ResponseEntity<ApiResponse<List<RoutePnlRow>>> getRoutePnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Route P&L fetched", reportService.getRoutePnl(startDate, endDate)));
    }

    @GetMapping("/pnl/routes/export")
    public ResponseEntity<byte[]> exportRoutePnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<RoutePnlRow> rows = reportService.getRoutePnl(startDate, endDate);
        String[] headers = {"From", "To", "Total Trips", "Revenue (₹)", "Trip Expenses (₹)", "Net P&L (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getFromCity(), r.getToCity(), String.valueOf(r.getTotalTrips()),
                safe(r.getRevenue()), safe(r.getTripExpenses()), safe(r.getNetPnl())
        }).toList();
        return export("route-pnl-" + startDate + "-" + endDate,
                "P&L Per Route — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── P&L by Vehicle Category (tyre type × body type) ───────────────────────

    @GetMapping("/pnl/category")
    public ResponseEntity<ApiResponse<List<CategoryPnlRow>>> getCategoryPnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success(
                "Category P&L fetched", reportService.getCategoryPnl(startDate, endDate)));
    }

    @GetMapping("/pnl/category/export")
    public ResponseEntity<byte[]> exportCategoryPnl(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<CategoryPnlRow> rows = reportService.getCategoryPnl(startDate, endDate);
        String[] headers = {"Tyre Type", "Vehicle Type", "Vehicles", "Revenue (₹)",
                "Diesel (₹)", "Salaries (₹)", "Spares (₹)", "Service (₹)", "Trip Exp (₹)", "Others (₹)",
                "Total Exp (₹)", "Profit & Loss (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getTyreType(), r.getVehicleType(), String.valueOf(r.getVehicleCount()),
                safe(r.getRevenue()), safe(r.getDiesel()), safe(r.getSalaries()), safe(r.getSpares()),
                safe(r.getService()), safe(r.getTripExpenses()), safe(r.getOthers()),
                safe(r.getTotalExpenses()), safe(r.getNetPnl())
        }).toList();
        return export("category-pnl-" + startDate + "-" + endDate,
                "P&L by Vehicle Category — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Inventory: Stock Summary ──────────────────────────────────────────────

    @GetMapping("/inventory/stock-summary")
    public ResponseEntity<ApiResponse<List<StockSummaryRow>>> getStockSummary() {
        return ResponseEntity.ok(ApiResponse.success("Stock summary fetched", reportService.getStockSummary()));
    }

    @GetMapping("/inventory/stock-summary/export")
    public ResponseEntity<byte[]> exportStockSummary(@RequestParam(defaultValue = "csv") String format) {
        List<StockSummaryRow> rows = reportService.getStockSummary();
        String[] headers = {"Part", "Part No.", "Category", "Unit", "Qty On Hand", "Min Level", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getPartName(), safe(r.getPartNumber()), safe(r.getCategory()), r.getUnit(),
                String.valueOf(r.getQuantityOnHand()), String.valueOf(r.getMinStockLevel()), r.getStockStatus()
        }).toList();
        return export("stock-summary", "Stock Summary", headers, data, format);
    }

    // ── Inventory: Stock Inward ───────────────────────────────────────────────

    @GetMapping("/inventory/inward")
    public ResponseEntity<ApiResponse<List<StockInwardRow>>> getStockInward(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Stock inward fetched", reportService.getStockInward(startDate, endDate)));
    }

    @GetMapping("/inventory/inward/export")
    public ResponseEntity<byte[]> exportStockInward(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<StockInwardRow> rows = reportService.getStockInward(startDate, endDate);
        String[] headers = {"Date & Time", "Part", "Part No.", "Category", "Unit", "Qty", "Unit Cost", "Total Cost", "Supplier", "Reference Type", "Received By", "Notes"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getTransactionDate()), r.getPartName(), safe(r.getPartNumber()), safe(r.getCategory()),
                r.getUnit(), String.valueOf(r.getQuantity()), safe(r.getUnitCost()), safe(r.getTotalCost()),
                safe(r.getSupplierName()), safe(r.getReferenceType()), safe(r.getReceivedBy()), safe(r.getNotes())
        }).toList();
        return export("stock-inward-" + startDate + "-" + endDate,
                "Stock Inward — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Inventory: Stock Outward ──────────────────────────────────────────────

    @GetMapping("/inventory/outward")
    public ResponseEntity<ApiResponse<List<StockOutwardRow>>> getStockOutward(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Stock outward fetched", reportService.getStockOutward(startDate, endDate)));
    }

    @GetMapping("/inventory/outward/export")
    public ResponseEntity<byte[]> exportStockOutward(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<StockOutwardRow> rows = reportService.getStockOutward(startDate, endDate);
        String[] headers = {"Date & Time", "Part", "Part No.", "Category", "Unit", "Qty", "Total Cost", "Type", "Vehicle", "Requested By", "Approved By", "Notes"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getTransactionDate()), r.getPartName(), safe(r.getPartNumber()), safe(r.getCategory()),
                r.getUnit(), String.valueOf(r.getQuantity()), safe(r.getTotalCost()), r.getTransactionType(),
                safe(r.getVehicleRegistration()), safe(r.getRequestedBy()), safe(r.getApprovedBy()), safe(r.getNotes())
        }).toList();
        return export("stock-outward-" + startDate + "-" + endDate,
                "Stock Outward — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Inventory: Part Requests ──────────────────────────────────────────────

    @GetMapping("/inventory/part-requests")
    public ResponseEntity<ApiResponse<List<PartRequestRow>>> getPartRequests(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Part requests fetched", reportService.getPartRequests(startDate, endDate)));
    }

    @GetMapping("/inventory/part-requests/export")
    public ResponseEntity<byte[]> exportPartRequests(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<PartRequestRow> rows = reportService.getPartRequests(startDate, endDate);
        String[] headers = {"Service Date", "Part", "Part No.", "Category", "Unit", "Qty Requested", "Qty Approved", "Vehicle", "Vehicle Type", "Requested By", "Approved By", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getServiceDate()), r.getPartName(), safe(r.getPartNumber()), safe(r.getCategory()),
                r.getUnit(), String.valueOf(r.getQuantityRequested()), String.valueOf(r.getQuantityApproved()),
                safe(r.getVehicleRegistration()), safe(r.getVehicleType()),
                safe(r.getRequestedBy()), safe(r.getApprovedBy()), r.getStatus()
        }).toList();
        return export("part-requests-" + startDate + "-" + endDate,
                "Part Request Register — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Inventory: Consumption by Vehicle ────────────────────────────────────

    @GetMapping("/inventory/consumption")
    public ResponseEntity<ApiResponse<List<ConsumptionByVehicleRow>>> getConsumptionByVehicle(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Consumption by vehicle fetched", reportService.getConsumptionByVehicle(startDate, endDate)));
    }

    @GetMapping("/inventory/consumption/export")
    public ResponseEntity<byte[]> exportConsumptionByVehicle(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<ConsumptionByVehicleRow> rows = reportService.getConsumptionByVehicle(startDate, endDate);
        String[] headers = {"Vehicle", "Vehicle Type", "Part Name", "Category", "Qty Consumed", "Total Cost (₹)"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getRegistrationNumber(), r.getVehicleType(),
                safe(r.getPartName()), safe(r.getPartCategory()),
                String.valueOf(r.getTimesConsumed()), safe(r.getTotalCost())
        }).toList();
        return export("consumption-by-vehicle-" + startDate + "-" + endDate,
                "Consumption by Vehicle — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Tyre: Inventory ───────────────────────────────────────────────────────

    @GetMapping("/tyres/inventory")
    public ResponseEntity<ApiResponse<List<TyreInventoryRow>>> getTyreInventory() {
        return ResponseEntity.ok(ApiResponse.success("Tyre inventory fetched", reportService.getTyreInventory()));
    }

    @GetMapping("/tyres/inventory/export")
    public ResponseEntity<byte[]> exportTyreInventory(@RequestParam(defaultValue = "csv") String format) {
        List<TyreInventoryRow> rows = reportService.getTyreInventory();
        String[] headers = {"Serial No.", "Brand", "Size", "Type", "Ply", "Purchase Date", "Cost", "Status", "Condition", "Lifetime KM", "Max KM", "% Used", "Retrds", "Expiry", "Fitted On", "Position"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getSerialNumber(), r.getBrand(), r.getSize(), r.getTyreType(), safe(r.getPlyRating()),
                safe(r.getPurchaseDate()), safe(r.getPurchaseCost()), r.getStatus(),
                // real-state condition: ever-retreaded wins, then second-hand, else new
                (r.getRetreadCount() > 0 || "RETREADED".equals(r.getPurchaseCondition())) ? "Retreaded"
                        : "SECOND_HAND".equals(r.getPurchaseCondition()) ? "Second Hand" : "New",
                String.valueOf(r.getTotalLifetimeKm()), String.valueOf(r.getMaxLifetimeKm()),
                r.getPercentLifeUsed() + "%", String.valueOf(r.getRetreadCount()),
                safe(r.getExpiryDate()), safe(r.getFittedOnVehicle()), safe(r.getFittedPosition())
        }).toList();
        return export("tyre-inventory", "Tyre Inventory", headers, data, format);
    }

    // ── Tyre: Fitting Register ────────────────────────────────────────────────

    @GetMapping("/tyres/fittings")
    public ResponseEntity<ApiResponse<List<TyreFittingRow>>> getTyreFittingRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Tyre fitting register fetched", reportService.getTyreFittingRegister(startDate, endDate)));
    }

    @GetMapping("/tyres/fittings/export")
    public ResponseEntity<byte[]> exportTyreFittingRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<TyreFittingRow> rows = reportService.getTyreFittingRegister(startDate, endDate);
        String[] headers = {"Fitted Date", "Vehicle", "Type", "Tyre Serial", "Brand", "Size", "Tyre Type", "Position", "Fitted At KM", "Fitted By"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getFittedDate()), r.getVehicleRegistration(), r.getVehicleType(),
                r.getTyreSerial(), r.getTyreBrand(), r.getTyreSize(), r.getTyreType(),
                r.getPosition(), String.valueOf(r.getFittedAtKm()), r.getFittedBy()
        }).toList();
        return export("tyre-fittings-" + startDate + "-" + endDate,
                "Tyre Fitting Register — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Tyre: Removal Register ────────────────────────────────────────────────

    @GetMapping("/tyres/removals")
    public ResponseEntity<ApiResponse<List<TyreRemovalRow>>> getTyreRemovalRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Tyre removal register fetched", reportService.getTyreRemovalRegister(startDate, endDate)));
    }

    @GetMapping("/tyres/removals/export")
    public ResponseEntity<byte[]> exportTyreRemovalRegister(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<TyreRemovalRow> rows = reportService.getTyreRemovalRegister(startDate, endDate);
        String[] headers = {"Removed Date", "Vehicle", "Type", "Tyre Serial", "Brand", "Size", "Position", "Fitted At KM", "Removed At KM", "KM Driven", "Reason", "Removed By"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getRemovedDate()), r.getVehicleRegistration(), r.getVehicleType(),
                r.getTyreSerial(), r.getTyreBrand(), r.getTyreSize(), r.getPosition(),
                String.valueOf(r.getFittedAtKm()), String.valueOf(r.getRemovedAtKm()),
                String.valueOf(r.getKmDriven()), r.getRemovalReason(), r.getRemovedBy()
        }).toList();
        return export("tyre-removals-" + startDate + "-" + endDate,
                "Tyre Removal Register — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Tyre: Life Report ─────────────────────────────────────────────────────

    @GetMapping("/tyres/life")
    public ResponseEntity<ApiResponse<List<TyreLifeRow>>> getTyreLifeReport() {
        return ResponseEntity.ok(ApiResponse.success("Tyre life report fetched", reportService.getTyreLifeReport()));
    }

    @GetMapping("/tyres/life/export")
    public ResponseEntity<byte[]> exportTyreLifeReport(@RequestParam(defaultValue = "csv") String format) {
        List<TyreLifeRow> rows = reportService.getTyreLifeReport();
        String[] headers = {"Serial No.", "Brand", "Size", "Type", "Fitted On", "Lifetime KM", "Max KM", "% Used", "Retreads", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getSerialNumber(), r.getBrand(), r.getSize(), r.getTyreType(),
                r.getFittedVehicleRegistration() == null ? "In stock"
                        : r.getFittedVehicleRegistration() + (r.getFittedPosition() != null ? " · " + r.getFittedPosition() : ""),
                String.valueOf(r.getTotalLifetimeKm()), String.valueOf(r.getMaxLifetimeKm()),
                r.getPercentLifeUsed() + "%", String.valueOf(r.getRetreadCount()), r.getStatus()
        }).toList();
        return export("tyre-life", "Tyre Life Report", headers, data, format);
    }

    // ── Tyre: Request Register ────────────────────────────────────────────────

    @GetMapping("/tyres/requests")
    public ResponseEntity<ApiResponse<List<TyreRequestRow>>> getTyreRequests(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Tyre requests fetched", reportService.getTyreRequests(startDate, endDate)));
    }

    @GetMapping("/tyres/requests/export")
    public ResponseEntity<byte[]> exportTyreRequests(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<TyreRequestRow> rows = reportService.getTyreRequests(startDate, endDate);
        String[] headers = {"Date", "Vehicle", "Type", "Position", "Requested By", "Approved By", "Issued Tyre", "Fitted At KM", "Status"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getCreatedAt()), r.getVehicleRegistration(), r.getVehicleType(), r.getPosition(),
                r.getRequestedBy(), safe(r.getApprovedBy()),
                r.getIssuedTyreSerial() != null ? r.getIssuedTyreSerial() + " / " + r.getIssuedTyreBrand() : "—",
                String.valueOf(r.getFittedAtKm()), r.getStatus()
        }).toList();
        return export("tyre-requests-" + startDate + "-" + endDate,
                "Tyre Request Register — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Tyre: Rotation Log ────────────────────────────────────────────────────

    @GetMapping("/tyres/rotations")
    public ResponseEntity<ApiResponse<List<TyreRotationRow>>> getTyreRotationLog(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate) {
        return ResponseEntity.ok(ApiResponse.success("Tyre rotation log fetched", reportService.getTyreRotationLog(startDate, endDate)));
    }

    @GetMapping("/tyres/rotations/export")
    public ResponseEntity<byte[]> exportTyreRotationLog(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<TyreRotationRow> rows = reportService.getTyreRotationLog(startDate, endDate);
        String[] headers = {"Date", "Vehicle", "Type", "Odometer KM", "Performed By", "Tyres Rotated", "Movements"};
        List<String[]> data = rows.stream().map(r -> {
            String movements = r.getMovements().stream()
                    .map(m -> m.getTyreSerial() + " " + m.getFromPosition() + "→" + m.getToPosition())
                    .collect(Collectors.joining("; "));
            return new String[]{
                    safe(r.getRotationDate()), r.getVehicleRegistration(), r.getVehicleType(),
                    String.valueOf(r.getOdometerKm()), r.getPerformedBy(),
                    String.valueOf(r.getTyresRotated()), movements
            };
        }).toList();
        return export("tyre-rotations-" + startDate + "-" + endDate,
                "Tyre Rotation Log — " + startDate + " to " + endDate, headers, data, format);
    }

    // ── Tyre: Cost per KM ─────────────────────────────────────────────────────

    @GetMapping("/tyres/cost-per-km")
    public ResponseEntity<ApiResponse<List<TyreCostPerKmRow>>> getTyreCostPerKm() {
        return ResponseEntity.ok(ApiResponse.success("Tyre cost per km fetched", reportService.getTyreCostPerKm()));
    }

    @GetMapping("/tyres/cost-per-km/export")
    public ResponseEntity<byte[]> exportTyreCostPerKm(@RequestParam(defaultValue = "csv") String format) {
        List<TyreCostPerKmRow> rows = reportService.getTyreCostPerKm();
        String[] headers = {"Serial No.", "Brand", "Size", "Type", "Status", "Purchase Cost", "Retread Cost", "Repair Cost", "Effective Cost", "Billable KM", "Cost / KM"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getSerialNumber(), r.getBrand(), r.getSize(), r.getTyreType(), r.getStatus(),
                String.valueOf(r.getPurchaseCost()), String.valueOf(r.getTotalRetreadingCost()),
                String.valueOf(r.getTotalRepairCost()), String.valueOf(r.getEffectiveCost()),
                String.valueOf(r.getBillableKm()), safe(r.getCostPerKm())
        }).toList();
        return export("tyre-cost-per-km", "Tyre Cost per KM", headers, data, format);
    }

    // ── Tyre: Replacement Forecast ────────────────────────────────────────────

    @GetMapping("/tyres/replacement-forecast")
    public ResponseEntity<ApiResponse<List<TyreReplacementRow>>> getTyreReplacementForecast() {
        return ResponseEntity.ok(ApiResponse.success("Tyre replacement forecast fetched", reportService.getTyreReplacementProjection()));
    }

    @GetMapping("/tyres/replacement-forecast/export")
    public ResponseEntity<byte[]> exportTyreReplacementForecast(@RequestParam(defaultValue = "csv") String format) {
        List<TyreReplacementRow> rows = reportService.getTyreReplacementProjection();
        String[] headers = {"Serial No.", "Brand", "Size", "Vehicle", "Position", "Fitted Date", "Lifetime KM", "Max KM", "Remaining KM", "% Used", "Urgency"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                r.getSerialNumber(), r.getBrand(), r.getSize(), r.getVehicleRegistration(), r.getPositionCode(),
                safe(r.getFittedDate()), String.valueOf(r.getTotalLifetimeKm()), String.valueOf(r.getMaxLifetimeKm()),
                String.valueOf(r.getRemainingKm()), r.getPercentLifeUsed() + "%", r.getUrgency()
        }).toList();
        return export("tyre-replacement-forecast", "Tyre Replacement Forecast", headers, data, format);
    }

    // ── Payroll Reports ────────────────────────────────────────────────────────

    @GetMapping("/payroll/summary")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<ApiResponse<List<PayrollSummaryReportRow>>> getPayrollSummary(
            @RequestParam String startDate, @RequestParam String endDate) {
        return ResponseEntity.ok(ApiResponse.success("OK",
                reportService.getPayrollSummary(LocalDate.parse(startDate), LocalDate.parse(endDate))));
    }

    @GetMapping("/payroll/summary/export")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<byte[]> exportPayrollSummary(
            @RequestParam String startDate, @RequestParam String endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<PayrollSummaryReportRow> rows = reportService.getPayrollSummary(
                LocalDate.parse(startDate), LocalDate.parse(endDate));
        String[] headers = {"Employee", "Role", "Designation", "Pay Cycle Start", "Pay Cycle End",
                "Present", "Absent", "Half Day", "Leave", "Total Days",
                "Basic Pay", "OT Pay", "Trip Bonus", "Extra Pay", "Gross Pay",
                "Deductions", "Net Pay", "Status", "Payment Date", "Mode",
                "Bank Name", "Account No", "IFSC", "A/C Holder"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getEmployeeName()), safe(r.getRole()), safe(r.getDesignation()),
                safe(r.getPayCycleStart()), safe(r.getPayCycleEnd()),
                String.valueOf(r.getPresentDays()), String.valueOf(r.getAbsentDays()),
                String.valueOf(r.getHalfDays()), String.valueOf(r.getLeaveDays()),
                String.valueOf(r.getTotalDays()),
                safe(r.getBasicPay()), safe(r.getOvertimePay()), safe(r.getTripBonus()),
                safe(r.getVehicleExtraPay()), safe(r.getGrossPay()),
                safe(r.getTotalDeductions()), safe(r.getNetPay()),
                safe(r.getPayrollStatus()), safe(r.getPaymentDate()), safe(r.getPaymentMode()),
                safe(r.getBankName()), safe(r.getAccountNumber()),
                safe(r.getIfscCode()), safe(r.getAccountHolderName())
        }).toList();
        return export("payroll-summary-" + startDate + "-" + endDate,
                "Payroll Summary — " + startDate + " to " + endDate, headers, data, format);
    }

    @GetMapping("/payroll/salary-register")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<ApiResponse<List<SalaryRegisterRow>>> getSalaryRegister(
            @RequestParam String startDate, @RequestParam String endDate) {
        return ResponseEntity.ok(ApiResponse.success("OK",
                reportService.getSalaryRegister(LocalDate.parse(startDate), LocalDate.parse(endDate))));
    }

    @GetMapping("/payroll/salary-register/export")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<byte[]> exportSalaryRegister(
            @RequestParam String startDate, @RequestParam String endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<SalaryRegisterRow> rows = reportService.getSalaryRegister(
                LocalDate.parse(startDate), LocalDate.parse(endDate));
        String[] headers = {"Employee", "Role", "Designation", "Pay Cycle Start", "Pay Cycle End",
                "Present", "Absent", "Half Day", "Leave", "Total Days", "Daily Rate",
                "Basic Pay", "OT Pay", "Trip Bonus", "Extra Pay", "Gross Pay",
                "Deductions Detail", "Total Deductions", "Net Pay",
                "Status", "Payment Date", "Mode", "Reference No",
                "Bank Name", "Account No", "IFSC", "A/C Holder"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getEmployeeName()), safe(r.getRole()), safe(r.getDesignation()),
                safe(r.getPayCycleStart()), safe(r.getPayCycleEnd()),
                String.valueOf(r.getPresentDays()), String.valueOf(r.getAbsentDays()),
                String.valueOf(r.getHalfDays()), String.valueOf(r.getLeaveDays()),
                String.valueOf(r.getTotalDays()), safe(r.getDailyRate()),
                safe(r.getBasicPay()), safe(r.getOvertimePay()), safe(r.getTripBonus()),
                safe(r.getVehicleExtraPay()), safe(r.getGrossPay()),
                safe(r.getDeductionsDetail()), safe(r.getTotalDeductions()), safe(r.getNetPay()),
                safe(r.getPayrollStatus()), safe(r.getPaymentDate()), safe(r.getPaymentMode()),
                safe(r.getReferenceNumber()),
                safe(r.getBankName()), safe(r.getAccountNumber()),
                safe(r.getIfscCode()), safe(r.getAccountHolderName())
        }).toList();
        return export("salary-register-" + startDate + "-" + endDate,
                "Salary Register — " + startDate + " to " + endDate, headers, data, format);
    }

    @GetMapping("/payroll/advances")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<ApiResponse<List<AdvanceRegisterRow>>> getAdvanceRegister(
            @RequestParam String startDate, @RequestParam String endDate) {
        return ResponseEntity.ok(ApiResponse.success("OK",
                reportService.getAdvanceRegister(LocalDate.parse(startDate), LocalDate.parse(endDate))));
    }

    @GetMapping("/payroll/advances/export")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<byte[]> exportAdvanceRegister(
            @RequestParam String startDate, @RequestParam String endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<AdvanceRegisterRow> rows = reportService.getAdvanceRegister(
                LocalDate.parse(startDate), LocalDate.parse(endDate));
        String[] headers = {"Employee", "Role", "Advance Date", "Amount",
                "Total Repaid", "Balance", "Fully Repaid", "Reason", "Approved By"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getEmployeeName()), safe(r.getRole()), safe(r.getAdvanceDate()),
                safe(r.getAmount()), safe(r.getTotalRepaid()), safe(r.getBalanceAmount()),
                r.isFullyRepaid() ? "Yes" : "No", safe(r.getReason()), safe(r.getApprovedBy())
        }).toList();
        return export("advance-register-" + startDate + "-" + endDate,
                "Advance Register — " + startDate + " to " + endDate, headers, data, format);
    }

    @GetMapping("/payroll/by-role")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<ApiResponse<List<PayrollByRoleRow>>> getPayrollByRole(
            @RequestParam String startDate, @RequestParam String endDate) {
        return ResponseEntity.ok(ApiResponse.success("OK",
                reportService.getPayrollByRole(LocalDate.parse(startDate), LocalDate.parse(endDate))));
    }

    @GetMapping("/payroll/by-role/export")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<byte[]> exportPayrollByRole(
            @RequestParam String startDate, @RequestParam String endDate,
            @RequestParam(defaultValue = "csv") String format) {
        List<PayrollByRoleRow> rows = reportService.getPayrollByRole(
                LocalDate.parse(startDate), LocalDate.parse(endDate));
        String[] headers = {"Role", "Employee Count", "Total Gross Pay", "Total Deductions", "Total Net Pay"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getRole()), String.valueOf(r.getEmployeeCount()),
                safe(r.getTotalGrossPay()), safe(r.getTotalDeductions()), safe(r.getTotalNetPay())
        }).toList();
        return export("payroll-by-role-" + startDate + "-" + endDate,
                "Payroll by Role — " + startDate + " to " + endDate, headers, data, format);
    }

    @GetMapping("/payroll/difference")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<ApiResponse<PayrollDifferenceResponse>> getPayrollDifference(
            @RequestParam String startDate, @RequestParam String endDate) {
        return ResponseEntity.ok(ApiResponse.success("OK",
                reportService.getPayrollDifference(LocalDate.parse(startDate), LocalDate.parse(endDate))));
    }

    @GetMapping("/payroll/difference/export")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<byte[]> exportPayrollDifference(
            @RequestParam String startDate, @RequestParam String endDate,
            @RequestParam(defaultValue = "csv") String format) {
        PayrollDifferenceResponse res = reportService.getPayrollDifference(
                LocalDate.parse(startDate), LocalDate.parse(endDate));
        String[] headers = {"Employee", "Role", "Gross (₹)", "Vehicle Cost (₹)", "Difference (₹)",
                "Trip Bonus (₹)", "Overtime (₹)", "Other (₹)"};
        List<String[]> data = new java.util.ArrayList<>(res.getRows().stream().map(r -> new String[]{
                safe(r.getEmployeeName()), safe(r.getRole()), safe(r.getGrossPay()),
                safe(r.getVehicleCost()), safe(r.getDifference()), safe(r.getTripBonus()),
                safe(r.getOvertimePay()), safe(r.getOtherPay())
        }).toList());
        data.add(new String[]{"TOTAL", "", safe(res.getTotalGross()), safe(res.getTotalVehicleCost()),
                safe(res.getTotalDifference()), safe(res.getTotalTripBonus()),
                safe(res.getTotalOvertime()), safe(res.getTotalOther())});
        return export("payroll-difference-" + startDate + "-" + endDate,
                "Payroll Difference (By Role vs Vehicle Cost) — " + startDate + " to " + endDate,
                headers, data, format);
    }

    @GetMapping("/payroll/ytd")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<ApiResponse<List<PayrollYtdRow>>> getPayrollYtd(
            @RequestParam(defaultValue = "0") int year) {
        int y = year > 0 ? year : java.time.LocalDate.now().getYear();
        return ResponseEntity.ok(ApiResponse.success("OK", reportService.getPayrollYtd(y)));
    }

    @GetMapping("/payroll/ytd/export")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<byte[]> exportPayrollYtd(
            @RequestParam(defaultValue = "0") int year,
            @RequestParam(defaultValue = "csv") String format) {
        int y = year > 0 ? year : java.time.LocalDate.now().getYear();
        List<PayrollYtdRow> rows = reportService.getPayrollYtd(y);
        String[] headers = {"Employee", "Role", "Designation", "Total Present Days",
                "Total Gross Pay", "Total Deductions", "Total Net Pay",
                "Bank Name", "Account No", "IFSC", "A/C Holder"};
        List<String[]> data = rows.stream().map(r -> new String[]{
                safe(r.getEmployeeName()), safe(r.getRole()), safe(r.getDesignation()),
                String.valueOf(r.getTotalPresentDays()),
                safe(r.getTotalGrossPay()), safe(r.getTotalDeductions()), safe(r.getTotalNetPay()),
                safe(r.getBankName()), safe(r.getAccountNumber()),
                safe(r.getIfscCode()), safe(r.getAccountHolderName())
        }).toList();
        return export("payroll-ytd-" + y, "Payroll YTD — " + y, headers, data, format);
    }

    @GetMapping("/payroll/vehicle-cost")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<ApiResponse<com.feros.api.dto.response.report.VehiclePayrollCostResponse>> getVehiclePayrollCost(
            @RequestParam(required = false) Long vehicleId,
            @RequestParam(defaultValue = "ALL") String role,
            @RequestParam String startDate,
            @RequestParam String endDate) {
        return ResponseEntity.ok(ApiResponse.success("OK",
                reportService.getVehiclePayrollCost(vehicleId, role,
                        LocalDate.parse(startDate), LocalDate.parse(endDate))));
    }

    @GetMapping("/payroll/vehicle-cost/export")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'OFFICE_STAFF')")
    public ResponseEntity<byte[]> exportVehiclePayrollCost(
            @RequestParam(required = false) Long vehicleId,
            @RequestParam(defaultValue = "ALL") String role,
            @RequestParam String startDate,
            @RequestParam String endDate,
            @RequestParam(defaultValue = "csv") String format) {
        var result = reportService.getVehiclePayrollCost(vehicleId, role,
                LocalDate.parse(startDate), LocalDate.parse(endDate));
        String[] headers = {"Date", "Vehicle No.", "Name", "Role", "Daily Pay (₹)", "Payroll Status"};
        List<String[]> data = result.getRows().stream().map(r -> new String[]{
                safe(r.getDate()), safe(r.getVehicleNumber()), safe(r.getStaffName()),
                safe(r.getRole()), safe(r.getDailyPay()), safe(r.getPayrollStatus())
        }).toList();
        return export("vehicle-payroll-cost-" + startDate + "-" + endDate,
                "Vehicle Payroll Cost — " + result.getVehicleNumber() + " (" + startDate + " to " + endDate + ")",
                headers, data, format);
    }

    // ── Daily Fleet Attendance ────────────────────────────────────────────────

    @GetMapping("/vehicles/daily-fleet-attendance")
    public ResponseEntity<ApiResponse<DailyFleetAttendanceReport>> getDailyFleetAttendance(
            @RequestParam(required = false) @DateTimeFormat(pattern = DATE_FORMAT) LocalDate date,
            @RequestParam(defaultValue = "INTRA_STATE") TripScope scope) {
        LocalDate reportDate = date != null ? date : TimeUtil.today();
        return ResponseEntity.ok(ApiResponse.success(
                "Daily fleet attendance fetched",
                reportService.getDailyFleetAttendance(reportDate, scope)));
    }

    // ── Daily Machine Attendance (equipment crew: operator + cleaner) ─────────

    @GetMapping("/equipment/daily-machine-attendance")
    public ResponseEntity<ApiResponse<DailyMachineAttendanceReport>> getDailyMachineAttendance(
            @RequestParam(required = false) @DateTimeFormat(pattern = DATE_FORMAT) LocalDate date) {
        LocalDate reportDate = date != null ? date : TimeUtil.today();
        return ResponseEntity.ok(ApiResponse.success(
                "Daily machine attendance fetched",
                reportService.getDailyMachineAttendance(reportDate)));
    }

    // ── Trip Summary ─────────────────────────────────────────────────────────

    @GetMapping("/trips/summary")
    public ResponseEntity<ApiResponse<List<TripSummaryRow>>> getTripSummary(
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate startDate,
            @RequestParam @DateTimeFormat(pattern = DATE_FORMAT) LocalDate endDate,
            @RequestParam(required = false) String orderNumber) {
        return ResponseEntity.ok(ApiResponse.success(
                "Trip summary fetched", reportService.getTripSummary(startDate, endDate, orderNumber)));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private ResponseEntity<byte[]> export(String filename, String title,
                                          String[] headers, List<String[]> data, String format) {
        if ("pdf".equalsIgnoreCase(format)) {
            return ReportExportUtil.pdfResponse(filename, ReportExportUtil.toPdf(tenantName(), title, headers, data));
        }
        return ReportExportUtil.csvResponse(filename, ReportExportUtil.toCsv(headers, data));
    }

    private String tenantName() {
        Long tenantId = com.feros.api.util.SecurityUtil.getCurrentTenantId();
        if (tenantId == null) return null;
        return tenantRepository.findById(tenantId)
                .map(com.feros.api.entity.Tenant::getCompanyName)
                .orElse(null);
    }

    private String safe(Object val) {
        return val != null ? val.toString() : "—";
    }

    // Build a report totals row: first cell "TOTAL" (serial is suppressed by ReportExportUtil),
    // numeric cells supplied by index, all other columns blank.
    private List<String[]> withTotals(List<String[]> data, int cols, java.util.Map<Integer, String> cells) {
        String[] row = new String[cols];
        java.util.Arrays.fill(row, "");
        row[0] = "TOTAL";
        cells.forEach((i, v) -> row[i] = v);
        List<String[]> out = new java.util.ArrayList<>(data);
        out.add(row);
        return out;
    }

    private java.math.BigDecimal sumBd(List<java.math.BigDecimal> vals) {
        return vals.stream().filter(java.util.Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
    }

    // Report export filters: null / blank / "ALL" means no filter.
    private boolean matches(String filter, String value) {
        if (filter == null || filter.isBlank() || "ALL".equals(filter)) return true;
        // Comma-separated = multi-select; single value stays backward-compatible.
        for (String f : filter.split(",")) {
            if (f.trim().equals(value)) return true;
        }
        return false;
    }

    private boolean matchesBool(String filter, Boolean value) {
        if (filter == null || filter.isBlank() || "ALL".equals(filter)) return true;
        return "YES".equals(filter) == Boolean.TRUE.equals(value);
    }

    // "500 / Ton" style freight rate per quantity
    private String rateQty(java.math.BigDecimal rate, String rateType) {
        if (rate == null) return "—";
        String basis = rateType == null || "—".equals(rateType) ? "" : " / " + rateType.replace("PER_", "").replace('_', ' ');
        return rate.stripTrailingZeros().toPlainString() + basis;
    }

    private static final java.time.format.DateTimeFormatter EXPORT_DT =
            java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");

    private String dt(java.time.LocalDateTime val) {
        return val != null ? val.format(EXPORT_DT) : "—";
    }

    /** Vehicle cell for the daily register export — tags lease vehicles and appends the shift window. */
    private String leaseVehicleLabel(AttendanceDailyRow r) {
        StringBuilder sb = new StringBuilder(safe(r.getVehicleRegistrationNumber()));
        if (r.isLease()) sb.append(" (Lease)");
        if (r.getShiftLabel() != null) sb.append(" · ").append(r.getShiftLabel());
        return sb.toString();
    }
}
