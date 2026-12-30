package com.feros.api.service.impl;

import com.feros.api.util.TimeUtil;
import com.feros.api.dto.request.DocumentRequest;
import com.feros.api.dto.request.StaffProfileRequest;
import com.feros.api.dto.request.UpdateDocumentRequest;
import com.feros.api.dto.response.DocumentResponse;
import com.feros.api.dto.response.DocumentListRow;
import com.feros.api.dto.response.DriverDocsResponse;
import com.feros.api.dto.response.StaffProfileResponse;
import com.feros.api.dto.response.VehicleImageResponse;
import com.feros.api.entity.*;
import com.feros.api.entity.master.*;
import com.feros.api.enums.PermitType;
import com.feros.api.exception.FerosException;
import com.feros.api.repository.*;
import com.feros.api.service.StaffProfileService;
import com.feros.api.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class StaffProfileServiceImpl implements StaffProfileService {

    private final StaffProfileRepository staffProfileRepository;
    private final com.feros.api.service.StaffAssignmentGuard staffAssignmentGuard;
    private final StaffDocumentRepository staffDocumentRepository;
    private final VehicleDocumentRepository vehicleDocumentRepository;
    private final VehicleImageRepository vehicleImageRepository;
    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final VehicleRepository vehicleRepository;
    private final DesignationRepository designationRepository;
    private final EmploymentTypeRepository employmentTypeRepository;
    private final CityRepository cityRepository;
    private final StateRepository stateRepository;
    private final DocumentTypeRepository documentTypeRepository;

    private Long getCurrentTenantId() {
        return SecurityUtil.getCurrentTenantId();
    }

    private Tenant getCurrentTenant() {
        return tenantRepository.findByIdAndIsActiveTrue(getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Tenant not found", HttpStatus.NOT_FOUND));
    }

    // Standard Indian PAN: 5 letters, 4 digits, 1 letter (e.g. ABCDE1234F).
    private static final java.util.regex.Pattern PAN_PATTERN =
            java.util.regex.Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");

    /** PAN is optional. When supplied it is trimmed + upper-cased and must match the standard format. */
    private static String normalizePan(String raw) {
        if (raw == null) return null;
        String pan = raw.trim().toUpperCase();
        if (pan.isEmpty()) return null;
        if (!PAN_PATTERN.matcher(pan).matches()) {
            throw new FerosException("Invalid PAN. Expected format: ABCDE1234F", HttpStatus.BAD_REQUEST);
        }
        return pan;
    }

    @Override
    @Transactional
    public StaffProfileResponse createOrUpdateProfile(Long userId, StaffProfileRequest request) {
        Long tenantId = getCurrentTenantId();
        Tenant tenant = getCurrentTenant();

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new FerosException("User not found", HttpStatus.NOT_FOUND));

        StaffProfile profile = staffProfileRepository
                .findByUserIdAndIsActiveTrue(userId)
                .orElse(StaffProfile.builder()
                        .user(user)
                        .tenant(tenant)
                        .isActive(true)
                        .build());

        if (request.getEmploymentTypeId() != null)
            profile.setEmploymentType(employmentTypeRepository
                    .findById(request.getEmploymentTypeId())
                    .orElseThrow(() -> new FerosException("Employment type not found",
                            HttpStatus.NOT_FOUND)));
        profile.setDateOfBirth(request.getDateOfBirth());
        profile.setJoiningDate(request.getJoiningDate());
        profile.setAddress(request.getAddress());
        profile.setPincode(request.getPincode());
        profile.setEmergencyContactName(request.getEmergencyContactName());
        profile.setEmergencyContactPhone(request.getEmergencyContactPhone());
        profile.setBankName(request.getBankName());
        profile.setAccountNumber(request.getAccountNumber());
        profile.setIfscCode(request.getIfscCode());
        profile.setAccountHolderName(request.getAccountHolderName());
        profile.setBankBranchName(request.getBankBranchName());
        profile.setAadharNumber(request.getAadharNumber());
        profile.setAadharName(request.getAadharName());
        profile.setPanNumber(normalizePan(request.getPanNumber()));
        profile.setNomineeName(request.getNomineeName());
        profile.setNomineeRelation(request.getNomineeRelation());
        profile.setNomineeDateOfBirth(request.getNomineeDateOfBirth());
        profile.setNomineeAadharNumber(request.getNomineeAadharNumber());
        profile.setLicenseNumber(request.getLicenseNumber());
        profile.setLicenseExpiryDate(request.getLicenseExpiryDate());
        profile.setProfilePhotoUrl(request.getProfilePhotoUrl());

        if (request.getSalaryType() != null)
            profile.setSalaryType(request.getSalaryType());
        profile.setMonthlySalary(request.getMonthlySalary());
        profile.setAllowedOffDays(request.getAllowedOffDays());
        if (request.getSkipCalendar() != null)
            profile.setSkipCalendar(request.getSkipCalendar());

        if (request.getCanAccessVehicles() != null)
            profile.setCanAccessVehicles(request.getCanAccessVehicles());
        if (request.getCanAccessEquipment() != null)
            profile.setCanAccessEquipment(request.getCanAccessEquipment());
        if (request.getCanAccessLeases() != null)
            profile.setCanAccessLeases(request.getCanAccessLeases());

        if (request.getDesignationId() != null)
            profile.setDesignation(designationRepository
                    .findByIdAndTenantId(request.getDesignationId(), tenantId)
                    .orElseThrow(() -> new FerosException("Designation not found",
                            HttpStatus.NOT_FOUND)));

        if (request.getCityId() != null)
            profile.setCity(cityRepository.findById(request.getCityId())
                    .orElseThrow(() -> new FerosException("City not found", HttpStatus.NOT_FOUND)));

        if (request.getStateId() != null)
            profile.setState(stateRepository.findById(request.getStateId())
                    .orElseThrow(() -> new FerosException("State not found",
                            HttpStatus.NOT_FOUND)));

        return mapToProfileResponse(staffProfileRepository.save(profile));
    }

    @Override
    public StaffProfileResponse getProfileByUserId(Long userId) {
        StaffProfile profile = staffProfileRepository
                .findByUserIdAndTenantIdAndIsActiveTrue(userId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Staff profile not found",
                        HttpStatus.NOT_FOUND));
        return mapToProfileResponse(profile);
    }

    @Override
    public List<StaffProfileResponse> getAllProfiles() {
        return getAllProfiles(false);
    }

    @Override
    public List<StaffProfileResponse> getAllProfiles(boolean equipmentOnly) {
        Long tenantId = getCurrentTenantId();
        List<StaffProfile> profiles = equipmentOnly
                ? staffProfileRepository.findByTenantIdAndIsActiveTrueAndCanAccessEquipmentTrue(tenantId)
                : staffProfileRepository.findByTenantIdAndIsActiveTrue(tenantId);
        java.util.Map<Long, String> busyByUser = staffAssignmentGuard.currentVehicleByUser(tenantId);
        return profiles.stream()
                .filter(p -> userRepository.existsById(p.getUser().getId()))
                .map(p -> {
                    StaffProfileResponse r = mapToProfileResponse(p);
                    r.setCurrentVehicle(busyByUser.get(p.getUser().getId()));
                    return r;
                })
                .toList();
    }

    @Override
    @Transactional
    public DocumentResponse addStaffDocument(Long userId, DocumentRequest request) {
        Long tenantId = getCurrentTenantId();

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new FerosException("User not found", HttpStatus.NOT_FOUND));

        DocumentType documentType = documentTypeRepository
                .findById(request.getDocumentTypeId())
                .orElseThrow(() -> new FerosException("Document type not found",
                        HttpStatus.NOT_FOUND));

        StaffDocument doc = StaffDocument.builder()
                .tenant(getCurrentTenant())
                .user(user)
                .documentType(documentType)
                .documentNumber(request.getDocumentNumber())
                .issueDate(request.getIssueDate())
                .expiryDate(request.getExpiryDate())
                .fileUrl(request.getFileUrl())
                .isVerified(false)
                .remarks(request.getRemarks())
                .cost(request.getCost())
                .paidOn(request.getPaidOn())
                .isActive(true)
                .build();

        return mapToDocumentResponse(staffDocumentRepository.save(doc));
    }

    @Override
    @Transactional
    public DocumentResponse updateStaffDocument(Long documentId, UpdateDocumentRequest request) {
        StaffDocument doc = staffDocumentRepository
                .findByIdAndTenantIdAndIsActiveTrue(documentId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Document not found", HttpStatus.NOT_FOUND));

        if (request.getDocumentNumber() != null) doc.setDocumentNumber(request.getDocumentNumber());
        if (request.getIssueDate()      != null) doc.setIssueDate(request.getIssueDate());
        if (request.getExpiryDate()     != null) doc.setExpiryDate(request.getExpiryDate());
        if (request.getFileUrl()        != null) doc.setFileUrl(request.getFileUrl());
        if (request.getRemarks()        != null) doc.setRemarks(request.getRemarks());
        if (request.getCost()           != null) doc.setCost(request.getCost());
        if (request.getPaidOn()         != null) doc.setPaidOn(request.getPaidOn());

        return mapToDocumentResponse(staffDocumentRepository.save(doc));
    }

    @Override
    public List<DocumentResponse> getStaffDocuments(Long userId) {
        return staffDocumentRepository
                .findByUserIdAndTenantIdAndIsActiveTrue(userId, getCurrentTenantId())
                .stream().map(this::mapToDocumentResponse).toList();
    }

    @Override
    @Transactional
    public DocumentResponse verifyStaffDocument(Long documentId) {
        StaffDocument doc = staffDocumentRepository
                .findByIdAndTenantIdAndIsActiveTrue(documentId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Document not found", HttpStatus.NOT_FOUND));
        doc.setIsVerified(true);
        return mapToDocumentResponse(staffDocumentRepository.save(doc));
    }

    @Override
    @Transactional
    public DocumentResponse addVehicleDocument(Long vehicleId, DocumentRequest request) {
        Long tenantId = getCurrentTenantId();

        Vehicle vehicle = vehicleRepository
                .findByIdAndTenantIdAndIsActiveTrue(vehicleId, tenantId)
                .orElseThrow(() -> new FerosException("Vehicle not found", HttpStatus.NOT_FOUND));

        DocumentType documentType = documentTypeRepository
                .findById(request.getDocumentTypeId())
                .orElseThrow(() -> new FerosException("Document type not found",
                        HttpStatus.NOT_FOUND));

        if (Boolean.FALSE.equals(documentType.getAllowMultiple())) {
            boolean exists = vehicleDocumentRepository
                    .findByVehicleIdAndTenantIdAndIsActiveTrue(vehicleId, tenantId)
                    .stream()
                    .anyMatch(d -> d.getDocumentType().getId().equals(documentType.getId()));
            if (exists)
                throw new FerosException(
                        documentType.getName() + " already exists for this vehicle. Delete the existing one before uploading a new one.",
                        HttpStatus.CONFLICT);
        }

        VehicleDocument doc = VehicleDocument.builder()
                .tenant(getCurrentTenant())
                .vehicle(vehicle)
                .documentType(documentType)
                .documentNumber(request.getDocumentNumber())
                .issuerName(request.getIssuerName())
                .permitType(request.getPermitType() != null ? PermitType.valueOf(request.getPermitType()) : null)
                .issueDate(request.getIssueDate())
                .expiryDate(request.getExpiryDate())
                .fileUrl(request.getFileUrl())
                .isVerified(false)
                .remarks(request.getRemarks())
                .cost(request.getCost())
                .paidOn(request.getPaidOn())
                .isActive(true)
                .build();

        return mapToDocumentResponse(vehicleDocumentRepository.save(doc));
    }

    @Override
    @Transactional
    public DocumentResponse updateVehicleDocument(Long documentId, UpdateDocumentRequest request) {
        VehicleDocument doc = vehicleDocumentRepository
                .findByIdAndTenantIdAndIsActiveTrue(documentId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Document not found", HttpStatus.NOT_FOUND));

        if (request.getDocumentNumber() != null) doc.setDocumentNumber(request.getDocumentNumber());
        if (request.getIssueDate()       != null) doc.setIssueDate(request.getIssueDate());
        if (request.getExpiryDate()      != null) doc.setExpiryDate(request.getExpiryDate());
        if (request.getFileUrl()         != null) doc.setFileUrl(request.getFileUrl());
        if (request.getIssuerName()      != null) doc.setIssuerName(request.getIssuerName());
        if (request.getPermitType()      != null) doc.setPermitType(PermitType.valueOf(request.getPermitType()));
        if (request.getRemarks()         != null) doc.setRemarks(request.getRemarks());
        if (request.getCost()            != null) doc.setCost(request.getCost());
        if (request.getPaidOn()          != null) doc.setPaidOn(request.getPaidOn());

        return mapToDocumentResponse(vehicleDocumentRepository.save(doc));
    }

    @Override
    public List<DocumentResponse> getVehicleDocuments(Long vehicleId) {
        return vehicleDocumentRepository
                .findByVehicleIdAndTenantIdAndIsActiveTrue(vehicleId, getCurrentTenantId())
                .stream().map(this::mapToDocumentResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DocumentListRow> getDocumentList(String entity, String status, String query, int withinDays) {
        Long tenantId = getCurrentTenantId();
        LocalDate today = TimeUtil.today();
        String wantEntity = entity == null ? "ALL" : entity.toUpperCase();
        String wantStatus = status == null ? "ALL" : status.toUpperCase();
        String q = query == null ? "" : query.trim().toLowerCase();

        List<DocumentListRow> rows = new ArrayList<>();

        if (!"STAFF".equals(wantEntity)) {
            for (VehicleDocument d : vehicleDocumentRepository.findByTenantIdAndIsActiveTrue(tenantId)) {
                rows.add(DocumentListRow.builder()
                        .documentId(d.getId())
                        .entityType("VEHICLE")
                        .ownerId(d.getVehicle().getId())
                        .ownerName(d.getVehicle().getRegistrationNumber())
                        .ownerSubtitle(d.getVehicle().getVehicleType() != null
                                ? d.getVehicle().getVehicleType().getName() : null)
                        .documentTypeId(d.getDocumentType().getId())
                        .documentTypeName(d.getDocumentType().getName())
                        .documentNumber(d.getDocumentNumber())
                        .issueDate(d.getIssueDate())
                        .expiryDate(d.getExpiryDate())
                        .fileUrl(d.getFileUrl())
                        .daysLeft(d.getExpiryDate() != null ? ChronoUnit.DAYS.between(today, d.getExpiryDate()) : null)
                        .status(statusOf(d.getExpiryDate(), today, withinDays))
                        .build());
            }
        }

        if (!"VEHICLE".equals(wantEntity)) {
            for (StaffDocument d : staffDocumentRepository.findByTenantIdAndIsActiveTrue(tenantId)) {
                String role = d.getUser().getRoles().stream().findFirst()
                        .map(r -> r.getName() != null ? r.getName().name() : null).orElse(null);
                rows.add(DocumentListRow.builder()
                        .documentId(d.getId())
                        .entityType("STAFF")
                        .ownerId(d.getUser().getId())
                        .ownerName(d.getUser().getName())
                        .ownerSubtitle(role)
                        .documentTypeId(d.getDocumentType().getId())
                        .documentTypeName(d.getDocumentType().getName())
                        .documentNumber(d.getDocumentNumber())
                        .issueDate(d.getIssueDate())
                        .expiryDate(d.getExpiryDate())
                        .fileUrl(d.getFileUrl())
                        .daysLeft(d.getExpiryDate() != null ? ChronoUnit.DAYS.between(today, d.getExpiryDate()) : null)
                        .status(statusOf(d.getExpiryDate(), today, withinDays))
                        .build());
            }
        }

        return rows.stream()
                .filter(r -> "ALL".equals(wantStatus) || wantStatus.equals(r.getStatus()))
                .filter(r -> q.isEmpty()
                        || (r.getOwnerName() != null && r.getOwnerName().toLowerCase().contains(q))
                        || (r.getDocumentNumber() != null && r.getDocumentNumber().toLowerCase().contains(q)))
                .sorted(Comparator.comparingInt((DocumentListRow r) -> statusRank(r.getStatus()))
                        .thenComparing(r -> r.getDaysLeft() == null ? Long.MAX_VALUE : r.getDaysLeft())
                        .thenComparing(r -> r.getOwnerName() == null ? "" : r.getOwnerName()))
                .toList();
    }

    private String statusOf(LocalDate expiry, LocalDate today, int withinDays) {
        if (expiry == null) return "ACTIVE";
        if (expiry.isBefore(today)) return "EXPIRED";
        if (!expiry.isAfter(today.plusDays(withinDays))) return "EXPIRING";
        return "ACTIVE";
    }

    private int statusRank(String status) {
        return switch (status) {
            case "EXPIRED" -> 0;
            case "EXPIRING" -> 1;
            default -> 2;
        };
    }

    @Override
    @Transactional
    public DocumentResponse verifyVehicleDocument(Long documentId) {
        VehicleDocument doc = vehicleDocumentRepository
                .findByIdAndTenantIdAndIsActiveTrue(documentId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Document not found", HttpStatus.NOT_FOUND));
        doc.setIsVerified(true);
        return mapToDocumentResponse(vehicleDocumentRepository.save(doc));
    }

    @Override
    @Transactional
    public void deleteVehicleDocument(Long documentId) {
        VehicleDocument doc = vehicleDocumentRepository
                .findByIdAndTenantIdAndIsActiveTrue(documentId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Document not found", HttpStatus.NOT_FOUND));
        doc.setIsActive(false);
        vehicleDocumentRepository.save(doc);
    }

    // ===================== DRIVER DOCS (mobile) =====================
    @Override
    @Transactional(readOnly = true)
    public DriverDocsResponse getDriverDocs(Long vehicleId) {
        Long userId   = SecurityUtil.getCurrentUserId();
        List<DocumentResponse> myDocs      = getStaffDocuments(userId);
        List<DocumentResponse> vehicleDocs = vehicleId != null ? getVehicleDocuments(vehicleId) : List.of();
        return new DriverDocsResponse(myDocs, vehicleDocs);
    }

    // ===================== VEHICLE IMAGES =====================
    @Override
    @Transactional
    public VehicleImageResponse addVehicleImage(Long vehicleId, String imageUrl, String caption) {
        Long tenantId = getCurrentTenantId();
        Vehicle vehicle = vehicleRepository
                .findByIdAndTenantIdAndIsActiveTrue(vehicleId, tenantId)
                .orElseThrow(() -> new FerosException("Vehicle not found", HttpStatus.NOT_FOUND));
        long existingCount = vehicleImageRepository.findByVehicleIdAndTenantIdAndIsActiveTrue(vehicleId, tenantId).size();
        if (existingCount >= 3) {
            throw new FerosException("Maximum 3 images allowed per vehicle", HttpStatus.BAD_REQUEST);
        }
        VehicleImage image = VehicleImage.builder()
                .tenant(getCurrentTenant())
                .vehicle(vehicle)
                .imageUrl(imageUrl)
                .caption(caption)
                .isActive(true)
                .build();
        return mapToImageResponse(vehicleImageRepository.save(image));
    }

    @Override
    public List<VehicleImageResponse> getVehicleImages(Long vehicleId) {
        return vehicleImageRepository
                .findByVehicleIdAndTenantIdAndIsActiveTrue(vehicleId, getCurrentTenantId())
                .stream().map(this::mapToImageResponse).toList();
    }

    @Override
    @Transactional
    public void deleteVehicleImage(Long imageId) {
        VehicleImage image = vehicleImageRepository
                .findByIdAndTenantIdAndIsActiveTrue(imageId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Image not found", HttpStatus.NOT_FOUND));
        image.setIsActive(false);
        vehicleImageRepository.save(image);
    }

    // ===================== MAPPERS =====================
    private StaffProfileResponse mapToProfileResponse(StaffProfile p) {
        String roleName = p.getUser().getRoles().stream()
                .findFirst()
                .map(r -> r.getName().name())
                .orElse(null);

        List<DocumentResponse> documents = staffDocumentRepository
                .findByUserIdAndTenantIdAndIsActiveTrue(p.getUser().getId(), p.getTenant().getId())
                .stream().map(this::mapToDocumentResponse).toList();

        return StaffProfileResponse.builder()
                .id(p.getId())
                .userId(p.getUser().getId())
                .userName(p.getUser().getName())
                .userPhone(p.getUser().getPhone())
                .roleName(roleName)
                .tenantId(p.getTenant().getId())
                .designationId(p.getDesignation() != null ? p.getDesignation().getId() : null)
                .designationName(p.getDesignation() != null ? p.getDesignation().getName() : null)
                .designationPayPerDay(p.getDesignation() != null ? p.getDesignation().getPayPerDay() : null)
                .employmentTypeId(p.getEmploymentType() != null ? p.getEmploymentType().getId() : null)
                .employmentTypeName(p.getEmploymentType() != null ? p.getEmploymentType().getName() : null)
                .dateOfBirth(p.getDateOfBirth())
                .joiningDate(p.getJoiningDate())
                .address(p.getAddress())
                .cityId(p.getCity() != null ? p.getCity().getId() : null)
                .cityName(p.getCity() != null ? p.getCity().getName() : null)
                .stateId(p.getState() != null ? p.getState().getId() : null)
                .stateName(p.getState() != null ? p.getState().getName() : null)
                .pincode(p.getPincode())
                .emergencyContactName(p.getEmergencyContactName())
                .emergencyContactPhone(p.getEmergencyContactPhone())
                .bankName(p.getBankName())
                .accountNumber(p.getAccountNumber())
                .ifscCode(p.getIfscCode())
                .accountHolderName(p.getAccountHolderName())
                .bankBranchName(p.getBankBranchName())
                .aadharNumber(p.getAadharNumber())
                .aadharName(p.getAadharName())
                .panNumber(p.getPanNumber())
                .nomineeName(p.getNomineeName())
                .nomineeRelation(p.getNomineeRelation())
                .nomineeDateOfBirth(p.getNomineeDateOfBirth())
                .nomineeAadharNumber(p.getNomineeAadharNumber())
                .licenseNumber(p.getLicenseNumber())
                .licenseExpiryDate(p.getLicenseExpiryDate())
                .licenseExpired(p.getLicenseExpiryDate() != null &&
                        p.getLicenseExpiryDate().isBefore(TimeUtil.today()))
                .profilePhotoUrl(p.getProfilePhotoUrl())
                .documents(documents)
                .salaryType(p.getSalaryType())
                .monthlySalary(p.getMonthlySalary())
                .allowedOffDays(p.getAllowedOffDays())
                .skipCalendar(p.getSkipCalendar())
                .isActive(p.getIsActive())
                .canAccessVehicles(p.getCanAccessVehicles() != null ? p.getCanAccessVehicles() : true)
                .canAccessEquipment(p.getCanAccessEquipment())
                .canAccessLeases(p.getCanAccessLeases())
                .createdAt(p.getCreatedAt())
                .updatedAt(p.getUpdatedAt())
                .build();
    }

    private DocumentResponse mapToDocumentResponse(StaffDocument d) {
        return DocumentResponse.builder()
                .id(d.getId())
                .documentTypeId(d.getDocumentType().getId())
                .documentTypeName(d.getDocumentType().getName())
                .documentNumber(d.getDocumentNumber())
                .issueDate(d.getIssueDate())
                .expiryDate(d.getExpiryDate())
                .isExpired(d.getExpiryDate() != null &&
                        d.getExpiryDate().isBefore(TimeUtil.today()))
                .fileUrl(d.getFileUrl())
                .isVerified(d.getIsVerified())
                .remarks(d.getRemarks())
                .cost(d.getCost())
                .paidOn(d.getPaidOn())
                .createdAt(d.getCreatedAt())
                .updatedAt(d.getUpdatedAt())
                .build();
    }

    private DocumentResponse mapToDocumentResponse(VehicleDocument d) {
        return DocumentResponse.builder()
                .id(d.getId())
                .documentTypeId(d.getDocumentType().getId())
                .documentTypeName(d.getDocumentType().getName())
                .documentNumber(d.getDocumentNumber())
                .issuerName(d.getIssuerName())
                .permitType(d.getPermitType() != null ? d.getPermitType().name() : null)
                .issueDate(d.getIssueDate())
                .expiryDate(d.getExpiryDate())
                .isExpired(d.getExpiryDate() != null &&
                        d.getExpiryDate().isBefore(TimeUtil.today()))
                .fileUrl(d.getFileUrl())
                .isVerified(d.getIsVerified())
                .remarks(d.getRemarks())
                .cost(d.getCost())
                .paidOn(d.getPaidOn())
                .createdAt(d.getCreatedAt())
                .updatedAt(d.getUpdatedAt())
                .build();
    }

    private VehicleImageResponse mapToImageResponse(VehicleImage img) {
        return VehicleImageResponse.builder()
                .id(img.getId())
                .imageUrl(img.getImageUrl())
                .caption(img.getCaption())
                .createdAt(img.getCreatedAt())
                .build();
    }
}