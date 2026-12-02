package com.feros.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StockInEditRequest {

    @NotNull(message = "Quantity is required")
    @DecimalMin(value = "0.001", message = "Quantity must be greater than 0")
    private BigDecimal quantity;

    private BigDecimal unitCost;
    private String supplierName;
    private String invoiceNo;
    private LocalDate invoiceDate;
    private LocalDate receivedDate; // stock entry date (maps to transaction createdAt) — allows backdating
    private String notes;
}
