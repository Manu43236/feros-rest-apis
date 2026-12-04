package com.feros.api.service.impl;

import com.feros.api.util.TimeUtil;
import com.feros.api.dto.request.AttendanceRequest;
import com.feros.api.dto.request.BulkAttendanceRequest;
import com.feros.api.dto.request.MarkMobilePresentRequest;
import com.feros.api.dto.request.MarkOwnAttendanceRequest;
import com.feros.api.dto.request.ReviewTripProofRequest;
import com.feros.api.dto.request.TripProofRequest;
import com.feros.api.dto.response.AttendanceResponse;
import com.feros.api.dto.response.TripProofResponse;
import com.feros.api.entity.*;
import com.feros.api.entity.master.AttendanceType;
import com.feros.api.entity.master.LeaveType;
import com.feros.api.enums.AttendanceApprovalStatus;
import com.feros.api.enums.NotificationType;
import com.feros.api.enums.RoleName;
import com.feros.api.exception.FerosException;
import com.feros.api.repository.*;
import com.feros.api.service.AttendanceService;
import com.feros.api.service.LocationResolverService;
import com.feros.api.service.NotificationService;
import com.feros.api.service.S3Service;
import com.feros.api.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AttendanceServiceImpl implements AttendanceService {

    private final AttendanceRepository attendanceRepository;
    private final TripProofRepository tripProofRepository;
    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final LrRepository lrRepository;
    private final AttendanceTypeRepository attendanceTypeRepository;
    private final LeaveTypeRepository leaveTypeRepository;
    private final S3Service s3Service;
    private final NotificationService notificationService;
    private final VehicleRepository vehicleRepository;
    private final VehicleStaffAssignmentRepository vehicleStaffAssignmentRepository;
    private final OrderStaffAllocationRepository orderStaffAllocationRepository;
    private final LocationResolverService locationResolverService;
    private final StaffProfileRepository staffProfileRepository;
    private final LeaseDriverAssignmentLogRepository leaseDriverAssignmentLogRepository;
    private final com.feros.api.repository.LeaseCleanerAssignmentLogRepository leaseCleanerAssignmentLogRepository;
    private final com.feros.api.repository.LeaseShiftAssignmentRepository leaseShiftAssignmentRepository;
    private final com.feros.api.repository.MachineOperatorAssignmentLogRepository machineOperatorAssignmentLogRepository;
    private final com.feros.api.repository.MachineCleanerAssignmentLogRepository machineCleanerAssignmentLogRepository;
    private final com.feros.api.repository.MachineShiftAssignmentRepository machineShiftAssignmentRepository;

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

    @Override
    @Transactional
    public AttendanceResponse markAttendance(AttendanceRequest request) {
        Long tenantId = getCurrentTenantId();

        if (attendanceRepository.existsByUserIdAndTenantIdAndAttendanceDateAndIsActiveTrue(
                request.getUserId(), tenantId, request.getAttendanceDate())) {
            throw new FerosException("Attendance already marked for this user on " +
                    request.getAttendanceDate(), HttpStatus.CONFLICT);
        }

        boolean isSupervisor = "SUPERVISOR".equals(SecurityUtil.getCurrentRole());
        AttendanceApprovalStatus status = isSupervisor
                ? AttendanceApprovalStatus.PENDING
                : AttendanceApprovalStatus.APPROVED;

        Attendance saved = saveAttendance(request, tenantId, status);

        if (isSupervisor) {
            notificationService.sendToRoles(saved.getTenant(), List.of(RoleName.ADMIN),
                    NotificationType.ATTENDANCE_PENDING,
                    "Attendance Pending Approval",
                    saved.getUser().getName() + " attendance for " + saved.getAttendanceDate() + " marked by supervisor. Please review.");
        }

        return mapToResponse(saved);
    }

    @Override
    @Transactional
    public AttendanceResponse markOwnAttendance(MarkOwnAttendanceRequest request) {
        Long tenantId = getCurrentTenantId();
        Long currentUserId = SecurityUtil.getCurrentUserId();
        LocalDate today = TimeUtil.today();

        if (attendanceRepository.existsByUserIdAndTenantIdAndAttendanceDateAndIsActiveTrue(
                currentUserId, tenantId, today)) {
            throw new FerosException("You have already marked attendance for today", HttpStatus.CONFLICT);
        }

        AttendanceRequest req = new AttendanceRequest();
        req.setUserId(currentUserId);
        req.setAttendanceDate(today);
        req.setAttendanceTypeId(request.getAttendanceTypeId());
        req.setLeaveTypeId(request.getLeaveTypeId());
        req.setLeaveReason(request.getLeaveReason());
        req.setRemarks(request.getRemarks());

        Attendance saved = saveAttendance(req, tenantId, AttendanceApprovalStatus.PENDING);
        if (request.getSelfieUrl() != null) saved.setSelfieUrl(request.getSelfieUrl());
        if (request.getLatitude()  != null) saved.setLatitude(request.getLatitude());
        if (request.getLongitude() != null) saved.setLongitude(request.getLongitude());
        Attendance finalSaved = attendanceRepository.save(saved);
        notificationService.sendToRoles(finalSaved.getTenant(), List.of(RoleName.SUPERVISOR),
                NotificationType.ATTENDANCE_PENDING,
                "Attendance Pending Approval",
                finalSaved.getUser().getName() + " has marked attendance for " + finalSaved.getAttendanceDate() + ". Please review.");
        return mapToResponse(finalSaved);
    }

    @Override
    @Transactional
    public AttendanceResponse approveAttendance(Long id) {
        Attendance attendance = attendanceRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Attendance not found", HttpStatus.NOT_FOUND));

        if (attendance.getApprovalStatus() != AttendanceApprovalStatus.PENDING) {
            throw new FerosException("Only PENDING attendance can be approved", HttpStatus.BAD_REQUEST);
        }

        attendance.setApprovalStatus(AttendanceApprovalStatus.APPROVED);
        attendance.setApprovedBy(getCurrentUser());
        attendance.setApprovedAt(TimeUtil.nowIst());
        return mapToResponse(attendanceRepository.save(attendance));
    }

    @Override
    @Transactional
    public AttendanceResponse rejectAttendance(Long id) {
        Attendance attendance = attendanceRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Attendance not found", HttpStatus.NOT_FOUND));

        if (attendance.getApprovalStatus() != AttendanceApprovalStatus.PENDING) {
            throw new FerosException("Only PENDING attendance can be rejected", HttpStatus.BAD_REQUEST);
        }

        attendance.setApprovalStatus(AttendanceApprovalStatus.REJECTED);
        attendance.setApprovedBy(getCurrentUser());
        attendance.setApprovedAt(TimeUtil.nowIst());
        Attendance saved = attendanceRepository.save(attendance);
        notificationService.sendToUser(saved.getTenant(), saved.getUser(), NotificationType.ATTENDANCE_REJECTED,
                "Attendance Rejected",
                "Your attendance for " + saved.getAttendanceDate() + " has been rejected. Please re-submit.");
        return mapToResponse(saved);
    }

    @Override
    public List<AttendanceResponse> getPendingAttendance() {
        Long tenantId = getCurrentTenantId();
        Map<LocalDate, VehicleDayMaps> byDate = new HashMap<>();
        return attendanceRepository
                .findByTenantIdAndApprovalStatusAndIsActiveTrue(tenantId, AttendanceApprovalStatus.PENDING)
                .stream().map(a -> {
                    VehicleDayMaps m = byDate.computeIfAbsent(
                            a.getAttendanceDate(), d -> buildVehicleDayMaps(tenantId, d));
                    return mapToResponse(a, m.latestForVehicle(), m.leaseDriverVehicleMap(), m.shiftByUser());
                }).toList();
    }

    @Override
    public List<AttendanceResponse> getRejectedAttendance() {
        Long tenantId = getCurrentTenantId();
        Map<LocalDate, VehicleDayMaps> byDate = new HashMap<>();
        return attendanceRepository
                .findByTenantIdAndApprovalStatusAndIsActiveTrue(tenantId, AttendanceApprovalStatus.REJECTED)
                .stream().map(a -> {
                    VehicleDayMaps m = byDate.computeIfAbsent(
                            a.getAttendanceDate(), d -> buildVehicleDayMaps(tenantId, d));
                    return mapToResponse(a, m.latestForVehicle(), m.leaseDriverVehicleMap(), m.shiftByUser());
                }).toList();
    }

    @Override
    public List<AttendanceResponse> getMyAttendance(java.time.LocalDate from, java.time.LocalDate to) {
        Long currentUserId = SecurityUtil.getCurrentUserId();
        return attendanceRepository
                .findByUserIdAndTenantIdAndAttendanceDateBetweenAndIsActiveTrueOrderByAttendanceDateDesc(
                        currentUserId, getCurrentTenantId(), from, to)
                .stream().map(this::mapToResponse).toList();
    }

    @Override
    @Transactional
    public List<AttendanceResponse> markBulkAttendance(BulkAttendanceRequest request) {
        Long tenantId = getCurrentTenantId();
        List<AttendanceResponse> responses = new ArrayList<>();

        boolean isSupervisor = "SUPERVISOR".equals(SecurityUtil.getCurrentRole());
        AttendanceApprovalStatus status = isSupervisor
                ? AttendanceApprovalStatus.PENDING
                : AttendanceApprovalStatus.APPROVED;

        for (BulkAttendanceRequest.AttendanceEntry entry : request.getEntries()) {
            if (attendanceRepository.existsByUserIdAndTenantIdAndAttendanceDateAndIsActiveTrue(
                    entry.getUserId(), tenantId, request.getAttendanceDate())) {
                continue; // skip already marked, don't throw
            }

            AttendanceRequest req = new AttendanceRequest();
            req.setUserId(entry.getUserId());
            req.setAttendanceDate(request.getAttendanceDate());
            req.setAttendanceTypeId(entry.getAttendanceTypeId());
            req.setLeaveTypeId(entry.getLeaveTypeId());
            req.setLeaveReason(entry.getLeaveReason());
            req.setRemarks(entry.getRemarks());

            responses.add(mapToResponse(saveAttendance(req, tenantId, status)));
        }

        if (isSupervisor && !responses.isEmpty()) {
            Tenant tenant = getCurrentTenant();
            notificationService.sendToRoles(tenant, List.of(RoleName.ADMIN),
                    NotificationType.ATTENDANCE_PENDING,
                    "Bulk Attendance Pending Approval",
                    responses.size() + " attendance record(s) for " + request.getAttendanceDate() + " marked by supervisor. Please review.");
        }

        return responses;
    }

    private Attendance saveAttendance(AttendanceRequest request, Long tenantId, AttendanceApprovalStatus approvalStatus) {
        Tenant tenant = getCurrentTenant();
        User user = userRepository.findById(request.getUserId())
                .orElseThrow(() -> new FerosException("User not found", HttpStatus.NOT_FOUND));

        AttendanceType attendanceType = attendanceTypeRepository
                .findById(request.getAttendanceTypeId())
                .orElseThrow(() -> new FerosException("Attendance type not found",
                        HttpStatus.NOT_FOUND));

        Attendance attendance = Attendance.builder()
                .tenant(tenant)
                .user(user)
                .attendanceDate(request.getAttendanceDate())
                .attendanceType(attendanceType)
                .leaveReason(request.getLeaveReason())
                .remarks(request.getRemarks())
                .markedBy(getCurrentUser())
                .markedAt(TimeUtil.nowIst())
                .approvalStatus(approvalStatus)
                .isActive(true)
                .build();

        if (request.getLeaveTypeId() != null) {
            LeaveType leaveType = leaveTypeRepository.findById(request.getLeaveTypeId())
                    .orElseThrow(() -> new FerosException("Leave type not found",
                            HttpStatus.NOT_FOUND));
            attendance.setLeaveType(leaveType);
        }

        return attendanceRepository.save(attendance);
    }

    @Override
    public List<AttendanceResponse> getAttendanceByDate(LocalDate date) {
        String role = SecurityUtil.getCurrentRole();
        Long tenantId = getCurrentTenantId();
        VehicleDayMaps maps = buildVehicleDayMaps(tenantId, date);
        Set<String> supervisorAllowedRoles = resolveSupervisorAllowedRoles(role);
        return attendanceRepository
                .findByTenantIdAndAttendanceDateAndIsActiveTrue(tenantId, date)
                .stream()
                .filter(a -> isVisibleToRole(a, role, supervisorAllowedRoles))
                .map(a -> mapToResponse(a, maps.latestForVehicle(), maps.leaseDriverVehicleMap(), maps.shiftByUser())).toList();
    }

    /** Vehicle-resolution maps for a single date: the per-slot current holder (VSA + lease overlay),
     *  the standing lease-driver fallback, and the shift-lease fallback. Shared by daily/pending/rejected. */
    private record VehicleDayMaps(Map<String, Long> latestForVehicle, Map<Long, String> leaseDriverVehicleMap,
                                  Map<Long, ShiftInfo> shiftByUser) {}

    /** A shift-lease crew member's vehicle + shift label for a given day. */
    private record ShiftInfo(String vehicleReg, String label) {}

    private static String shiftLabel(com.feros.api.entity.LeaseShift s) {
        return "Shift " + s.getShiftNumber()
                + " (" + String.format("%02d:%02d", s.getStartTime().getHour(), s.getStartTime().getMinute())
                + "–" + String.format("%02d:%02d", s.getEndTime().getHour(), s.getEndTime().getMinute()) + ")";
    }

    private static String shiftLabel(com.feros.api.entity.WorkOrderShift s) {
        return "Shift " + s.getShiftNumber()
                + " (" + String.format("%02d:%02d", s.getStartTime().getHour(), s.getStartTime().getMinute())
                + "–" + String.format("%02d:%02d", s.getEndTime().getHour(), s.getEndTime().getMinute()) + ")";
    }

    private static void mergeShift(Map<Long, ShiftInfo> m, Long userId, String reg, String label) {
        m.merge(userId, new ShiftInfo(reg, label),
                (old, add) -> new ShiftInfo(old.vehicleReg(), old.label() + ", " + add.label()));
    }

    private VehicleDayMaps buildVehicleDayMaps(Long tenantId, LocalDate date) {
        // Lease logs overlapping the date → the latest-assigned lease driver per vehicle.
        // A leased vehicle's driver lives here, not in VSA — so this is the truth for those vehicles.
        Map<Long, LeaseDriverAssignmentLog> leaseWinnerByVehicle = leaseDriverAssignmentLogRepository
                .findOverlappingByTenantId(tenantId, date.atStartOfDay(), date.atTime(23, 59, 59))
                .stream()
                .filter(l -> l.getDriverStaff() != null && l.getDriverStaff().getUser() != null)
                .collect(Collectors.toMap(
                        l -> l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b));

        // "vehicleId:role" → userId of the current holder of that slot (one driver + one cleaner per vehicle)
        Map<String, Long> latestForVehicle = new HashMap<>(vehicleStaffAssignmentRepository
                .findOverlappingForTenant(tenantId, date, date).stream()
                .collect(Collectors.groupingBy(a -> {
                    String r = a.getUser().getRoles().stream()
                            .findFirst().map(ro -> ro.getName().name()).orElse("UNKNOWN");
                    return a.getVehicle().getId() + ":" + r;
                }))
                .entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> e.getValue().stream()
                                .max(Comparator.comparing(VehicleStaffAssignment::getAssignedFrom)
                                        .thenComparing(VehicleStaffAssignment::getCreatedAt))
                                .map(a -> a.getUser().getId())
                                .orElseThrow())));
        // A vehicle on lease → the lease driver holds its DRIVER slot, superseding any stale VSA
        // left open on that vehicle. Order vehicles have no lease log, so they are untouched.
        // BUT a lease that ENDED earlier today (unassigned on `date`) has handed the vehicle over —
        // it must not displace a VSA assigned later the same day. Only override when the lease is still
        // ongoing beyond today, or when no VSA holds the slot (so the outgoing lease driver still shows).
        leaseWinnerByVehicle.forEach((vehicleId, log) -> {
            boolean ongoingBeyondToday = log.getUnassignedAt() == null
                    || log.getUnassignedAt().toLocalDate().isAfter(date);
            String key = vehicleId + ":DRIVER";
            if (ongoingBeyondToday || !latestForVehicle.containsKey(key))
                latestForVehicle.put(key, log.getDriverStaff().getUser().getId());
        });

        // Same for the CLEANER slot of a leased vehicle (independent of the driver slot).
        Map<Long, LeaseCleanerAssignmentLog> leaseCleanerWinnerByVehicle = leaseCleanerAssignmentLogRepository
                .findOverlappingByTenantId(tenantId, date.atStartOfDay(), date.atTime(23, 59, 59))
                .stream()
                .filter(l -> l.getCleanerStaff() != null && l.getCleanerStaff().getUser() != null)
                .collect(Collectors.toMap(
                        l -> l.getLeaseVehicleAssignment().getVehicle().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b));
        leaseCleanerWinnerByVehicle.forEach((vehicleId, log) -> {
            boolean ongoingBeyondToday = log.getUnassignedAt() == null
                    || log.getUnassignedAt().toLocalDate().isAfter(date);
            String key = vehicleId + ":CLEANER";
            if (ongoingBeyondToday || !latestForVehicle.containsKey(key))
                latestForVehicle.put(key, log.getCleanerStaff().getUser().getId());
        });

        // userId → registration for lease drivers + cleaners (fallback when they have no VSA of their own)
        Map<Long, String> leaseDriverVehicleMap = leaseWinnerByVehicle.values().stream()
                // a driver who moved between vehicles keeps only their latest vehicle
                .collect(Collectors.toMap(
                        l -> l.getDriverStaff().getUser().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b))
                .values().stream()
                .collect(Collectors.toMap(
                        l -> l.getDriverStaff().getUser().getId(),
                        l -> l.getLeaseVehicleAssignment().getVehicle().getRegistrationNumber()));
        leaseCleanerWinnerByVehicle.values().stream()
                .collect(Collectors.toMap(
                        l -> l.getCleanerStaff().getUser().getId(),
                        l -> l,
                        (a, b) -> a.getAssignedAt().isAfter(b.getAssignedAt()) ? a : b))
                .values()
                .forEach(l -> leaseDriverVehicleMap.putIfAbsent(
                        l.getCleanerStaff().getUser().getId(),
                        l.getLeaseVehicleAssignment().getVehicle().getRegistrationNumber()));

        // Shift-duty leases: crew lives only in LeaseShiftAssignment (no VSA, no standing lease log).
        // workDate == the shift's start date == the attendance date (night shift credited to start date).
        Map<Long, ShiftInfo> shiftByUser = new HashMap<>();
        for (com.feros.api.entity.LeaseShiftAssignment sa :
                leaseShiftAssignmentRepository.findOverlappingByTenantId(tenantId, date, date)) {
            String reg = sa.getLeaseVehicleAssignment().getVehicle().getRegistrationNumber();
            String label = shiftLabel(sa.getLeaseShift());
            if (sa.getDriverStaff() != null && sa.getDriverStaff().getUser() != null)
                mergeShift(shiftByUser, sa.getDriverStaff().getUser().getId(), reg, label);
            if (sa.getCleanerStaff() != null && sa.getCleanerStaff().getUser() != null)
                mergeShift(shiftByUser, sa.getCleanerStaff().getUser().getId(), reg, label);
        }
        return new VehicleDayMaps(latestForVehicle, leaseDriverVehicleMap, shiftByUser);
    }

    private Set<String> resolveSupervisorAllowedRoles(String role) {
        if (!"SUPERVISOR".equals(role)) return Set.of();
        StaffProfile profile = staffProfileRepository
                .findByUserIdAndIsActiveTrue(SecurityUtil.getCurrentUserId())
                .orElse(null);
        Set<String> allowed = new HashSet<>();
        // Vehicle OR lease access manages drivers + cleaners (lease vehicles carry
        // their own driver/cleaner crew, same as owned vehicles).
        if (profile == null
                || Boolean.TRUE.equals(profile.getCanAccessVehicles())
                || Boolean.TRUE.equals(profile.getCanAccessLeases())) {
            allowed.add("DRIVER");
            allowed.add("CLEANER");
        }
        if (profile != null && Boolean.TRUE.equals(profile.getCanAccessEquipment())) {
            allowed.add("OPERATOR");
        }
        return allowed;
    }

    private boolean isVisibleToRole(Attendance a, String callerRole, Set<String> supervisorAllowedRoles) {
        String targetRole = a.getUser().getRoles().stream()
                .findFirst().map(r -> r.getName().name()).orElse("");
        return switch (callerRole) {
            case "SUPERVISOR" -> supervisorAllowedRoles.contains(targetRole);
            case "OFFICE_STAFF" -> !targetRole.equals("ADMIN");
            default -> true; // ADMIN, SUPER_ADMIN see all
        };
    }

    @Override
    public List<AttendanceResponse> getAttendanceByUser(Long userId, LocalDate from, LocalDate to) {
        String role = SecurityUtil.getCurrentRole();
        User targetUser = userRepository.findById(userId)
                .orElseThrow(() -> new FerosException("User not found", HttpStatus.NOT_FOUND));
        String targetRole = targetUser.getRoles().stream()
                .findFirst().map(r -> r.getName().name()).orElse("");

        if ("SUPERVISOR".equals(role) && !resolveSupervisorAllowedRoles(role).contains(targetRole)) {
            throw new FerosException("Access denied", HttpStatus.FORBIDDEN);
        }
        if ("OFFICE_STAFF".equals(role) && targetRole.equals("ADMIN")) {
            throw new FerosException("Access denied", HttpStatus.FORBIDDEN);
        }

        return attendanceRepository
                .findByUserIdAndTenantIdAndAttendanceDateBetweenAndIsActiveTrue(
                        userId, getCurrentTenantId(), from, to)
                .stream().map(this::mapToResponse).toList();
    }

    @Override
    @Transactional
    public List<AttendanceResponse> bulkApproveAttendance(List<Long> ids) {
        Long tenantId = getCurrentTenantId();
        User approver = getCurrentUser();
        List<AttendanceResponse> results = new ArrayList<>();
        for (Long id : ids) {
            Attendance attendance = attendanceRepository
                    .findByIdAndTenantIdAndIsActiveTrue(id, tenantId)
                    .orElseThrow(() -> new FerosException("Attendance not found: " + id, HttpStatus.NOT_FOUND));
            if (attendance.getApprovalStatus() == AttendanceApprovalStatus.PENDING) {
                attendance.setApprovalStatus(AttendanceApprovalStatus.APPROVED);
                attendance.setApprovedBy(approver);
                attendance.setApprovedAt(TimeUtil.nowIst());
                results.add(mapToResponse(attendanceRepository.save(attendance)));
            }
        }
        return results;
    }

    @Override
    @Transactional
    public List<AttendanceResponse> bulkRejectAttendance(List<Long> ids) {
        Long tenantId = getCurrentTenantId();
        User approver = getCurrentUser();
        List<AttendanceResponse> results = new ArrayList<>();
        for (Long id : ids) {
            Attendance attendance = attendanceRepository
                    .findByIdAndTenantIdAndIsActiveTrue(id, tenantId)
                    .orElseThrow(() -> new FerosException("Attendance not found: " + id, HttpStatus.NOT_FOUND));
            if (attendance.getApprovalStatus() == AttendanceApprovalStatus.PENDING) {
                attendance.setApprovalStatus(AttendanceApprovalStatus.REJECTED);
                attendance.setApprovedBy(approver);
                attendance.setApprovedAt(TimeUtil.nowIst());
                Attendance saved = attendanceRepository.save(attendance);
                notificationService.sendToUser(saved.getTenant(), saved.getUser(), NotificationType.ATTENDANCE_REJECTED,
                        "Attendance Rejected",
                        "Your attendance for " + saved.getAttendanceDate() + " has been rejected. Please re-submit.");
                results.add(mapToResponse(saved));
            }
        }
        return results;
    }

    @Override
    @Transactional
    public AttendanceResponse updateAttendance(Long id, AttendanceRequest request) {
        Attendance attendance = attendanceRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Attendance not found", HttpStatus.NOT_FOUND));

        AttendanceType attendanceType = attendanceTypeRepository
                .findById(request.getAttendanceTypeId())
                .orElseThrow(() -> new FerosException("Attendance type not found",
                        HttpStatus.NOT_FOUND));

        attendance.setAttendanceType(attendanceType);
        attendance.setLeaveReason(request.getLeaveReason());
        attendance.setRemarks(request.getRemarks());
        attendance.setMarkedBy(getCurrentUser());

        if (request.getSignInTime() != null) {
            attendance.setMarkedAt(request.getSignInTime());
        }
        if (request.getSignOutTime() != null) {
            if (request.getSignInTime() != null && request.getSignOutTime().isBefore(request.getSignInTime())) {
                throw new FerosException("Sign-out time cannot be before sign-in time", HttpStatus.BAD_REQUEST);
            }
            attendance.setMarkedOutAt(request.getSignOutTime());
        }

        if (request.getLeaveTypeId() != null) {
            LeaveType leaveType = leaveTypeRepository.findById(request.getLeaveTypeId())
                    .orElseThrow(() -> new FerosException("Leave type not found",
                            HttpStatus.NOT_FOUND));
            attendance.setLeaveType(leaveType);
        } else {
            attendance.setLeaveType(null);
        }

        attendance.setApprovalStatus(AttendanceApprovalStatus.APPROVED);
        attendance.setApprovedBy(getCurrentUser());
        attendance.setApprovedAt(TimeUtil.nowIst());

        return mapToResponse(attendanceRepository.save(attendance));
    }

    @Override
    @Transactional
    public void deleteAttendance(Long id) {
        Attendance attendance = attendanceRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Attendance not found", HttpStatus.NOT_FOUND));
        attendance.setIsActive(false);
        attendanceRepository.save(attendance);
    }

    @Override
    @Transactional
    public void clearSignOut(Long id) {
        Attendance attendance = attendanceRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Attendance not found", HttpStatus.NOT_FOUND));
        attendance.setMarkedOutAt(null);
        attendanceRepository.save(attendance);
    }

    @Override
    @Transactional
    public TripProofResponse addTripProof(Long userId, TripProofRequest request) {
        Long tenantId = getCurrentTenantId();

        Lr lr = lrRepository.findByIdAndTenantIdAndIsActiveTrue(request.getLrId(), tenantId)
                .orElseThrow(() -> new FerosException("LR not found", HttpStatus.NOT_FOUND));

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new FerosException("User not found", HttpStatus.NOT_FOUND));

        TripProof proof = TripProof.builder()
                .tenant(getCurrentTenant())
                .lr(lr)
                .user(user)
                .latitude(request.getLatitude())
                .longitude(request.getLongitude())
                .imageUrl(request.getImageUrl())
                .capturedAt(request.getCapturedAt() != null ? request.getCapturedAt() : TimeUtil.nowIst())
                .isReviewed(false)
                .isActive(true)
                .build();

        return mapToTripProofResponse(tripProofRepository.save(proof));
    }

    @Override
    public List<TripProofResponse> getTripProofsByLr(Long lrId) {
        return tripProofRepository.findByLrIdAndIsActiveTrue(lrId)
                .stream().map(this::mapToTripProofResponse).toList();
    }

    @Override
    public List<TripProofResponse> getTripProofsByUser(Long userId) {
        return tripProofRepository.findByUserIdAndIsActiveTrue(userId)
                .stream().map(this::mapToTripProofResponse).toList();
    }

    @Override
    @Transactional
    public TripProofResponse reviewTripProof(Long proofId, ReviewTripProofRequest request) {
        TripProof proof = tripProofRepository
                .findByIdAndTenantIdAndIsActiveTrue(proofId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Trip proof not found", HttpStatus.NOT_FOUND));

        proof.setIsReviewed(true);
        proof.setReviewedBy(getCurrentUser());
        proof.setReviewedAt(TimeUtil.nowIst());
        proof.setReviewRemarks(request.getReviewRemarks());

        return mapToTripProofResponse(tripProofRepository.save(proof));
    }

    /** Equipment reg/serial the user is on for a date — operator/cleaner standing log first,
     *  then shift-duty crew (shift WOs keep crew only in MachineShiftAssignment). Null if on no machine. */
    /** Equipment label + optional shift label. shiftLabel is non-null only when the machine
     *  came from a MachineShiftAssignment (standing operator/cleaner logs have no shift). */
    private record MachineInfo(String label, String shiftLabel) {}

    private MachineInfo resolveMachineForUser(Long userId, Long tenantId, LocalDate date) {
        LocalDateTime from = date.atStartOfDay(), to = date.atTime(23, 59, 59);
        String m = machineOperatorAssignmentLogRepository
                .findOverlappingByOperatorUserId(userId, tenantId, from, to).stream().findFirst()
                .map(l -> equipmentLabel(l.getMachineAssignment().getEquipment())).orElse(null);
        if (m == null) m = machineCleanerAssignmentLogRepository
                .findOverlappingByCleanerUserId(userId, tenantId, from, to).stream().findFirst()
                .map(l -> equipmentLabel(l.getMachineAssignment().getEquipment())).orElse(null);
        if (m != null) return new MachineInfo(m, null);

        com.feros.api.entity.MachineShiftAssignment ms = machineShiftAssignmentRepository
                .findByOperatorUserIdAndWorkDate(userId, date).stream().findFirst().orElse(null);
        if (ms == null) ms = machineShiftAssignmentRepository
                .findByCleanerUserIdAndWorkDate(userId, date).stream().findFirst().orElse(null);
        if (ms != null) return new MachineInfo(
                equipmentLabel(ms.getMachineAssignment().getEquipment()),
                shiftLabel(ms.getWorkOrderShift()));
        return new MachineInfo(null, null);
    }

    private static String equipmentLabel(com.feros.api.entity.Equipment eq) {
        return eq.getRegistrationNumber() != null ? eq.getRegistrationNumber() : eq.getSerialNumber();
    }

    // ===================== MAPPERS =====================
    private AttendanceResponse mapToResponse(Attendance a) {
        return mapToResponse(a, Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap());
    }

    private AttendanceResponse mapToResponse(Attendance a, Map<String, Long> latestForVehicle) {
        return mapToResponse(a, latestForVehicle, Collections.emptyMap(), Collections.emptyMap());
    }

    private AttendanceResponse mapToResponse(Attendance a, Map<String, Long> latestForVehicle,
                                             Map<Long, String> leaseDriverVehicleMap,
                                             Map<Long, ShiftInfo> shiftByUser) {
        String roleName = a.getUser().getRoles().stream()
                .findFirst().map(r -> r.getName().name()).orElse(null);

        // Duty hours & label
        String dutyLabel = "Full Day";
        Double dutyHours = null;
        boolean canUndoOut = false;

        if (a.getMarkedOutAt() != null && a.getMarkedAt() != null) {
            long totalMinutes = Duration.between(a.getMarkedAt(), a.getMarkedOutAt()).toMinutes();
            dutyHours  = Math.round(totalMinutes / 6.0) / 10.0; // 1 decimal place
            dutyLabel  = dutyHours + " hrs";
            canUndoOut = Duration.between(a.getMarkedOutAt(), TimeUtil.nowIst()).toMinutes() <= 10;
        }

        // Resolve vehicle — role-aware swap dedup: only suppress if same role has a later assignment
        String userRole = a.getUser().getRoles().stream()
                .findFirst().map(r -> r.getName().name()).orElse("UNKNOWN");
        String assignedVehicleNumber = vehicleStaffAssignmentRepository.findOverlappingByUser(
                a.getUser().getId(), a.getTenant().getId(), a.getAttendanceDate(), a.getAttendanceDate())
                .stream()
                .max(Comparator.comparing(VehicleStaffAssignment::getAssignedFrom)
                        .thenComparing(VehicleStaffAssignment::getCreatedAt))
                .map(vsa -> {
                    // If unassigned today, don't show vehicle — sync with vehicle list
                    if (vsa.getAssignedTo() != null
                            && vsa.getAssignedTo().equals(a.getAttendanceDate())
                            && a.getAttendanceDate().equals(TimeUtil.today())) {
                        return null;
                    }
                    Long latestUserId = latestForVehicle.get(vsa.getVehicle().getId() + ":" + userRole);
                    return (latestUserId == null || latestUserId.equals(a.getUser().getId()))
                            ? vsa.getVehicle().getRegistrationNumber() : null;
                })
                .orElse(null);
        // ponytail: fallback 1 — standing assignment lapsed but driver is on an active order trip
        if (assignedVehicleNumber == null) {
            assignedVehicleNumber = orderStaffAllocationRepository
                    .findActiveOnDateForUser(a.getUser().getId(), a.getTenant().getId(), a.getAttendanceDate())
                    .stream().findFirst()
                    .map(sa -> sa.getVehicleAllocation().getVehicle().getRegistrationNumber())
                    .orElse(null);
        }
        // ponytail: fallback 2 — driver assigned via lease, no VSA record exists
        if (assignedVehicleNumber == null) {
            assignedVehicleNumber = leaseDriverVehicleMap.get(a.getUser().getId());
        }
        // fallback 3 — shift-duty lease: crew lives only in LeaseShiftAssignment for this date
        ShiftInfo shift = shiftByUser.get(a.getUser().getId());
        if (assignedVehicleNumber == null && shift != null) {
            assignedVehicleNumber = shift.vehicleReg();
        }

        // Shift label belongs to whatever is shown: vehicle if present (web: vehicle ?? machine),
        // else the machine's shift. Vehicle label only pins when the shown vehicle IS the shift's vehicle.
        MachineInfo machine = resolveMachineForUser(a.getUser().getId(), a.getTenant().getId(), a.getAttendanceDate());
        String vehicleShiftLabel = shift != null && shift.vehicleReg().equals(assignedVehicleNumber) ? shift.label() : null;
        return AttendanceResponse.builder()
                .assignedMachineNumber(machine.label())
                .shiftLabel(assignedVehicleNumber != null ? vehicleShiftLabel : machine.shiftLabel())
                .id(a.getId())
                .userId(a.getUser().getId())
                .userName(a.getUser().getName())
                .userPhone(a.getUser().getPhone())
                .roleName(roleName)
                .attendanceDate(a.getAttendanceDate())
                .attendanceTypeId(a.getAttendanceType().getId())
                .attendanceTypeName(a.getAttendanceType().getName())
                .leaveTypeId(a.getLeaveType() != null ? a.getLeaveType().getId() : null)
                .leaveTypeName(a.getLeaveType() != null ? a.getLeaveType().getName() : null)
                .leaveReason(a.getLeaveReason())
                .markedById(a.getMarkedBy().getId())
                .markedByName(a.getMarkedBy().getName())
                .markedAt(a.getMarkedAt())
                .markedOutAt(a.getMarkedOutAt())
                .dutyLabel(dutyLabel)
                .dutyHours(dutyHours)
                .canUndoOut(canUndoOut)
                .remarks(a.getRemarks())
                .approvalStatus(a.getApprovalStatus())
                .approvedById(a.getApprovedBy() != null ? a.getApprovedBy().getId() : null)
                .approvedByName(a.getApprovedBy() != null ? a.getApprovedBy().getName() : null)
                .approvedAt(a.getApprovedAt())
                .assignedVehicleNumber(assignedVehicleNumber)
                .selfieUrl(a.getSelfieUrl() != null ? s3Service.getPublicUrl(a.getSelfieUrl()) : null)
                .latitude(a.getLatitude())
                .longitude(a.getLongitude())
                .locationName(a.getLocationName())
                .createdAt(a.getCreatedAt())
                .updatedAt(a.getUpdatedAt())
                .build();
    }

    @Override
    @Transactional
    public AttendanceResponse markMobilePresent(MarkMobilePresentRequest request) {
        Long tenantId = getCurrentTenantId();
        Long currentUserId = SecurityUtil.getCurrentUserId();
        LocalDate today = TimeUtil.today();

        if (attendanceRepository.existsByUserIdAndTenantIdAndAttendanceDateAndIsActiveTrueAndApprovalStatusNot(
                currentUserId, tenantId, today, AttendanceApprovalStatus.REJECTED)) {
            throw new FerosException("You have already marked attendance for today", HttpStatus.CONFLICT);
        }

        com.feros.api.entity.master.AttendanceType presentType = attendanceTypeRepository
                .findByNameIgnoreCase("PRESENT")
                .orElseThrow(() -> new FerosException(
                        "PRESENT attendance type not configured. Contact admin.", HttpStatus.NOT_FOUND));

        User user = getCurrentUser();

        // If a rejected record exists for today, reset it instead of inserting a new one
        // (unique constraint allows only one record per user per day)
        Attendance attendance = attendanceRepository
                .findByUserIdAndTenantIdAndAttendanceDateAndIsActiveTrue(currentUserId, tenantId, today)
                .orElseGet(() -> Attendance.builder()
                        .tenant(getCurrentTenant())
                        .user(user)
                        .attendanceDate(today)
                        .isActive(true)
                        .build());

        attendance.setAttendanceType(presentType);
        attendance.setSelfieUrl(request.getSelfieUrl());
        attendance.setLatitude(request.getLatitude());
        attendance.setLongitude(request.getLongitude());
        attendance.setLocationName(locationResolverService.resolve(request.getLatitude(), request.getLongitude()));
        attendance.setRemarks(request.getRemarks());
        attendance.setMarkedBy(user);
        attendance.setMarkedAt(TimeUtil.nowIst());
        attendance.setApprovalStatus(AttendanceApprovalStatus.PENDING);
        attendance.setApprovedBy(null);
        attendance.setApprovedAt(null);

        return mapToResponse(attendanceRepository.save(attendance));
    }

    @Override
    public AttendanceResponse getTodayAttendanceStatus() {
        return attendanceRepository
                .findByUserIdAndTenantIdAndAttendanceDateAndIsActiveTrue(
                        SecurityUtil.getCurrentUserId(), getCurrentTenantId(), TimeUtil.today())
                .map(this::mapToResponse)
                .orElse(null);
    }

    @Override
    @Transactional
    public AttendanceResponse markOut() {
        Long userId   = SecurityUtil.getCurrentUserId();
        Long tenantId = getCurrentTenantId();

        Attendance attendance = attendanceRepository
                .findByUserIdAndTenantIdAndAttendanceDateAndIsActiveTrue(userId, tenantId, TimeUtil.today())
                .orElseThrow(() -> new FerosException("No attendance record found for today", HttpStatus.NOT_FOUND));

        if (attendance.getApprovalStatus() == AttendanceApprovalStatus.REJECTED) {
            throw new FerosException("Cannot mark out — attendance is rejected", HttpStatus.BAD_REQUEST);
        }
        if (attendance.getMarkedOutAt() != null) {
            throw new FerosException("Already marked out for today", HttpStatus.CONFLICT);
        }

        if (lrRepository.existsInTransitLrForDriver(userId, tenantId)) {
            throw new FerosException("You have an active trip in progress. Complete the trip before marking out.", HttpStatus.BAD_REQUEST);
        }

        attendance.setMarkedOutAt(TimeUtil.nowIst());
        AttendanceResponse response = mapToResponse(attendanceRepository.save(attendance));

        // Auto-unassign from vehicle on mark-out
        vehicleRepository.findAssignedVehiclesByStaffUserId(userId).stream().findFirst().ifPresent(vehicle -> {
            vehicleStaffAssignmentRepository
                    .findByUserIdAndTenantIdAndAssignedToIsNullAndIsActiveTrue(userId, tenantId)
                    .ifPresent(a -> {
                        a.setAssignedTo(TimeUtil.today());
                        vehicleStaffAssignmentRepository.save(a);
                    });
            if (vehicle.getCurrentDriver() != null && vehicle.getCurrentDriver().getId().equals(userId)) {
                vehicle.setCurrentDriver(null);
            } else if (vehicle.getCurrentCleaner() != null && vehicle.getCurrentCleaner().getId().equals(userId)) {
                vehicle.setCurrentCleaner(null);
            }
            vehicleRepository.save(vehicle);
        });

        return response;
    }

    @Override
    @Transactional
    public AttendanceResponse undoOut() {
        Long userId   = SecurityUtil.getCurrentUserId();
        Long tenantId = getCurrentTenantId();

        Attendance attendance = attendanceRepository
                .findByUserIdAndTenantIdAndAttendanceDateAndIsActiveTrue(userId, tenantId, TimeUtil.today())
                .orElseThrow(() -> new FerosException("No attendance record found for today", HttpStatus.NOT_FOUND));

        if (attendance.getMarkedOutAt() == null) {
            throw new FerosException("No out record to undo", HttpStatus.BAD_REQUEST);
        }

        long minutesSinceOut = Duration.between(attendance.getMarkedOutAt(), TimeUtil.nowIst()).toMinutes();
        if (minutesSinceOut > 10) {
            throw new FerosException("Undo window expired — out was marked more than 10 minutes ago", HttpStatus.BAD_REQUEST);
        }

        attendance.setMarkedOutAt(null);
        AttendanceResponse response = mapToResponse(attendanceRepository.save(attendance));

        // Re-assign to vehicle — reverse the auto-unassign that happened on mark-out
        vehicleStaffAssignmentRepository
                .findTopByUserIdAndTenantIdAndAssignedToAndIsActiveTrueOrderByCreatedAtDesc(
                        userId, tenantId, TimeUtil.today())
                .ifPresent(vsa -> {
                    vsa.setAssignedTo(null);
                    vehicleStaffAssignmentRepository.save(vsa);
                    Vehicle v = vsa.getVehicle();
                    boolean isDriver = vsa.getUser().getRoles().stream()
                            .anyMatch(r -> r.getName() == RoleName.DRIVER);
                    if (isDriver) v.setCurrentDriver(vsa.getUser());
                    else v.setCurrentCleaner(vsa.getUser());
                    vehicleRepository.save(v);
                });

        return response;
    }

    private TripProofResponse mapToTripProofResponse(TripProof p) {
        return TripProofResponse.builder()
                .id(p.getId())
                .lrId(p.getLr().getId())
                .lrNumber(p.getLr().getLrNumber())
                .userId(p.getUser().getId())
                .userName(p.getUser().getName())
                .latitude(p.getLatitude())
                .longitude(p.getLongitude())
                .imageUrl(p.getImageUrl())
                .capturedAt(p.getCapturedAt())
                .isReviewed(p.getIsReviewed())
                .reviewedById(p.getReviewedBy() != null ? p.getReviewedBy().getId() : null)
                .reviewedByName(p.getReviewedBy() != null ? p.getReviewedBy().getName() : null)
                .reviewedAt(p.getReviewedAt())
                .reviewRemarks(p.getReviewRemarks())
                .createdAt(p.getCreatedAt())
                .updatedAt(p.getUpdatedAt())
                .build();
    }
}