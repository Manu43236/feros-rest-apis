package com.feros.api.dto.response;

import java.math.BigDecimal;

import com.feros.api.enums.ServicePartStatus;
import lombok.*;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EquipmentServicePartResponse {
    private Long id;
    private Long taskId;
    private Long sparePartId;
    private String sparePartName;
    private String partNumber;
    private String unit;
    private BigDecimal quantityRequested;
    private BigDecimal quantityApproved;
    private ServicePartStatus status;
    private String rejectionReason;
    private String requestedByName;
    private LocalDateTime createdAt;
    // Store-keeper approval context
    private BigDecimal availableStock;
    private String serviceNumber;
    private String equipmentName;
}
