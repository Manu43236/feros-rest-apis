package com.feros.api.dto.response.report;

import lombok.*;

/**
 * Full staff directory row for the Admin > Reports > Staff & Performance > Staff Directory report.
 * Carries every field collected when onboarding / adding / editing a staff member
 * (see {@link com.feros.api.entity.StaffProfile}, {@link com.feros.api.entity.User} and
 * {@link com.feros.api.dto.request.StaffProfileRequest}) — excluding only secrets
 * (PIN, tokens) and internal audit columns.
 *
 * Bank account number, IFSC and Aadhaar numbers are intentionally shown in full: the
 * endpoint is already restricted to SUPER_ADMIN / ADMIN / OFFICE_STAFF and tenant-scoped.
 * All values are pre-formatted Strings so the table and CSV/PDF exports render uniformly;
 * null/absent values are left null for the UI's dash() / export safe() helpers.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StaffDirectoryRow {
    private Long staffId;
    private String name;
    private String staffNo;
    private String role;
    private String designation;
    private String employmentType;
    private String status;            // Active / Inactive
    private String phone;
    private String dateOfBirth;
    private String joiningDate;

    // Address
    private String address;
    private String city;
    private String state;
    private String pincode;

    // Emergency contact
    private String emergencyContactName;
    private String emergencyContactPhone;

    // Bank (full numbers — authorised admin report users only)
    private String bankName;
    private String bankBranchName;
    private String accountHolderName;
    private String accountNumber;
    private String ifscCode;

    // Identity
    private String aadharNumber;
    private String aadharName;
    private String panNumber;

    // Driving licence
    private String licenseNumber;
    private String licenseExpiryDate;

    // Nominee
    private String nomineeName;
    private String nomineeRelation;
    private String nomineeDateOfBirth;
    private String nomineeAadharNumber;

    // Payroll
    private String salaryType;
    private String monthlySalary;
    private String allowedOffDays;
    private String skipCalendar;      // Yes / No

    // Module access
    private String canAccessVehicles; // Yes / No
    private String canAccessEquipment;
    private String canAccessLeases;

    private String profilePhotoUrl;
}
