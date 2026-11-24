package com.feros.api.dto.response;

import com.feros.api.enums.StockReferenceType;
import com.feros.api.enums.StockTransactionType;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SparePartsTransactionResponse {
    private Long id;
    private Long sparePartId;
    private String partName;
    private String unit;
    private StockTransactionType transactionType;
    private BigDecimal quantity;
    private BigDecimal unitCost;
    private BigDecimal totalCost;
    private StockReferenceType referenceType;
    private Long servicePartId;
    private String serviceNumber;
    private String vehicleRegistrationNumber;
    private String equipmentName;
    private String requestedByName;   // supervisor who raised the DEF/consumable request (CONSUMABLE only)
    private String supplierName;
    private String invoiceNo;
    private LocalDate invoiceDate;
    private String notes;
    private Long createdById;
    private String createdByName;
    private LocalDateTime createdAt;
}
