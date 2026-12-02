package com.feros.api.dto.response.report;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class FleetUtilizationRow {
    private Long vehicleId;
    private String registrationNumber;
    private String vehicleType;
    private String vehicleBodyType;
    /** Number of days in the selected period. */
    private int totalDays;
    // Each day the vehicle sits in exactly one bucket; the five sum to totalDays.
    private int assignedDays;    // booked to an order, not yet loaded (live-only; see note in service)
    private int inTransitDays;   // a trip was in progress
    private int breakdownDays;   // breakdown or in-repair/maintenance (downtime)
    private int onLeaseDays;     // held under a vehicle lease
    private int availableDays;   // idle
}
