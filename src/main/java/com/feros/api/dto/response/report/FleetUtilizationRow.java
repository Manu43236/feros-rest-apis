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
    /** Days within the period the vehicle was busy (a trip was in progress). */
    private int busyDays;
}
