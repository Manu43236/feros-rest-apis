package com.feros.api.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StockAdjustRequest {

    @NotNull(message = "New quantity is required")
    @DecimalMin(value = "0", message = "Quantity cannot be negative")
    private BigDecimal newQuantity;

    private BigDecimal unitCost;
    private String reason;
}
