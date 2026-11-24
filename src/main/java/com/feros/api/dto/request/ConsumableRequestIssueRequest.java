package com.feros.api.dto.request;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class ConsumableRequestIssueRequest {
    private Long sparePartId;
    private BigDecimal quantity;
    private String notes;
}
