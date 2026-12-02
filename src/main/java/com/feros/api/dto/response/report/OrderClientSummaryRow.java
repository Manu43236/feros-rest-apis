package com.feros.api.dto.response.report;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@Builder
public class OrderClientSummaryRow {
    private Long clientId;
    private String clientName;
    private int totalOrders;
    private int completedOrders;
    private int inProgressOrders;
    private int cancelledOrders;
    private BigDecimal totalWeight;
    private BigDecimal totalWeightFulfilled;
    private BigDecimal totalFreightAmount;
    private BigDecimal balance;   // outstanding across the client's orders
    private int billingPendingOrders;    // completed orders with ≥1 LR not yet invoiced
    private int billingCompletedOrders;  // orders where every LR is invoiced
    private BigDecimal collection;        // advances + payments received across the client's orders
    private BigDecimal pendingValue;      // order value − collection (non-cancelled orders)
}
