package com.feros.api.dto.response.report;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Builder
public class OrderRegisterRow {
    private Long orderId;
    private String orderNumber;
    private LocalDate orderDate;
    private LocalDate expectedDeliveryDate;
    private String clientName;
    private String materialType;
    private String fromCity;
    private String fromState;
    private String toCity;
    private String toState;
    private BigDecimal totalWeight;
    private BigDecimal totalWeightFulfilled;  // delivered qty (DELIVERED LRs only)
    private BigDecimal loadedWeightQty;       // loaded qty (all non-cancelled LRs)
    private String billingOn;                 // LOADED_WEIGHT / DELIVERED_WEIGHT — the freight basis
    private String freightRateType;
    private BigDecimal freightRate;
    private BigDecimal totalFreightAmount;
    private String orderStatus;
    private String orderPaymentStatus;
    private BigDecimal shortfallWeight;  // booked − delivered; the quantity not delivered
    private String shortCloseReason;     // reason the balance was dropped (null = not short-closed)
    private String invoiceStatus;       // INVOICED / NOT_INVOICED
    private BigDecimal advanceReceived;  // advance received from party
    private BigDecimal paidAmount;       // payments received (excludes advance) = received − advance
    private BigDecimal deductionAmount;  // deductions applied against the order
    private BigDecimal balance;          // order value − received − deductions
    private long vehicleCount;
    private Integer durationDays;
}
