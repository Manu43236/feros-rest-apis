package com.feros.api.dto.response;

import com.feros.api.enums.LrStatus;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LrResponse {
    private Long id;
    private Long tenantId;
    private String lrNumber;
    private String paperLrNumber;

    private Long orderId;
    private String orderNumber;

    private Long vehicleAllocationId;
    private Long vehicleId;
    private String vehicleRegistrationNumber;
    private String vehicleTypeName;

    private Long clientId;
    private String clientName;

    // Billing party for this LR (order's billing client, else the placing client).
    // The invoice LR picker groups by this, not by clientId.
    private Long billingClientId;
    private String billingClientName;

    private String materialTypeName;
    // Unit of measure for the weight fields below (order's unit; "Tons" default).
    private String unitName;

    private String fromCity;
    private String fromState;
    private String toCity;
    private String toState;

    private LocalDate lrDate;
    private BigDecimal vehicleCapacity;
    private BigDecimal allocatedWeight;
    private BigDecimal loadedWeight;
    private BigDecimal overloadWeight;
    private BigDecimal deliveredWeight;
    private BigDecimal weightVariance;
    private Boolean isOverloaded;

    // Billable amounts (same basis as invoice creation) — lets the invoice-creation
    // preview sum selected LRs client-side. billableAmount = freight + charges + checkpost fines.
    private BigDecimal freightAmount;
    private BigDecimal chargesAmount;
    private BigDecimal checkpostFineAmount;
    private BigDecimal billableAmount;

    private LocalDateTime loadedAt;
    private LocalDateTime deliveredAt;

    private java.math.BigDecimal currentVehicleOdometer;
    private java.math.BigDecimal startOdometer;
    private LocalDateTime startOdometerRecordedAt;
    private java.math.BigDecimal endOdometer;
    private LocalDateTime endOdometerRecordedAt;

    private String ewayBillNumber;
    private LocalDate ewayBillDate;
    private LocalDate ewayBillValidUpto;

    private LrStatus lrStatus;
    private String remarks;

    private Long invoiceId;
    private String invoiceNumber;

    private List<LrCheckpostResponse> checkposts;
    private List<LrChargeResponse> charges;

    private Long createdById;
    private String createdByName;

    private Long driverId;
    private String driverName;
    private String driverPhone;

    private Long cleanerId;
    private String cleanerName;
    private String cleanerPhone;

    private String startedByName;
    private String startedByRole;
    private String completedByName;
    private String completedByRole;

    private Boolean isActive;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}