package com.feros.api.entity;

import com.feros.api.entity.master.City;
import com.feros.api.entity.master.EmploymentType;
import com.feros.api.entity.master.State;
import com.feros.api.enums.SalaryType;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Table(name = "staff_profiles")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StaffProfile extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "designation_id")
    private Designation designation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employment_type_id", nullable = false)
    private EmploymentType employmentType;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Column(name = "joining_date")
    private LocalDate joiningDate;

    @Column(name = "address", columnDefinition = "TEXT")
    private String address;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "city_id")
    private City city;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "state_id")
    private State state;

    @Column(name = "pincode")
    private String pincode;

    @Column(name = "emergency_contact_name")
    private String emergencyContactName;

    @Column(name = "emergency_contact_phone")
    private String emergencyContactPhone;

    @Column(name = "bank_name")
    private String bankName;

    @Column(name = "account_number")
    private String accountNumber;

    @Column(name = "ifsc_code")
    private String ifscCode;

    @Column(name = "account_holder_name")
    private String accountHolderName;

    @Column(name = "bank_branch_name")
    private String bankBranchName;

    @Column(name = "aadhar_number")
    private String aadharNumber;

    @Column(name = "aadhar_name")
    private String aadharName;

    @Column(name = "pan_number")
    private String panNumber;

    @Column(name = "nominee_name")
    private String nomineeName;

    @Column(name = "nominee_relation")
    private String nomineeRelation;

    @Column(name = "nominee_date_of_birth")
    private LocalDate nomineeDateOfBirth;

    @Column(name = "nominee_aadhar_number")
    private String nomineeAadharNumber;

    @Column(name = "license_number")
    private String licenseNumber;

    @Column(name = "license_expiry_date")
    private LocalDate licenseExpiryDate;

    @Column(name = "profile_photo_url")
    private String profilePhotoUrl;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "salary_type", nullable = false)
    private SalaryType salaryType = SalaryType.MONTHLY;

    @Column(name = "monthly_salary", precision = 12, scale = 2)
    private java.math.BigDecimal monthlySalary;

    // Monthly staff: paid offs allowed per month. Offs beyond this are deducted at
    // monthlySalary/daysInMonth per off. Null = 0 allowance. Ignored for DAILY staff.
    @Column(name = "allowed_off_days")
    private Integer allowedOffDays;

    // Monthly staff: true → every calendar day counts (no Sundays/holidays free);
    // false → Sundays + tenant holidays are free. Default false. Ignored for DAILY staff.
    @Builder.Default
    @Column(name = "skip_calendar", nullable = false)
    private Boolean skipCalendar = false;

    @Builder.Default
    @Column(name = "is_active")
    private Boolean isActive = true;

    @Builder.Default
    @Column(name = "can_access_vehicles", nullable = false)
    private Boolean canAccessVehicles = true;

    @Builder.Default
    @Column(name = "can_access_equipment", nullable = false)
    private Boolean canAccessEquipment = false;

    @Builder.Default
    @Column(name = "can_access_leases", nullable = false)
    private Boolean canAccessLeases = false;
}