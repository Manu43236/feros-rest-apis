package com.feros.api.dto.response.report;

import lombok.*;

import java.time.LocalDate;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DailyFleetAttendanceReport {
    private LocalDate date;
    private String scope;          // "Local" or "Out Station"
    private int totalVehicles;
    private int drivers;
    private int cleaners;
    private int unassigned;
    private int empty;
    private List<String> unassignedDrivers;   // present, no vehicle — "Empty" view
    private List<String> unassignedCleaners;
    private List<DailyFleetAttendanceRow> rows;
}
