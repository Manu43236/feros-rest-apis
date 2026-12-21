package com.feros.api.dto.request;

import com.feros.api.enums.TyrePurchaseCondition;
import com.feros.api.enums.TyreType;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
public class TyreBulkRequest {
    // Common to the whole batch
    private TyrePurchaseCondition purchaseCondition;
    private BigDecimal kmAtPurchase;
    private Integer retreadCountAtPurchase;
    private LocalDate purchaseDate;
    private String supplierName;
    private String invoiceNumber;

    // One entry per tyre — each carries its own specs
    private List<Item> tyres;

    @Data
    public static class Item {
        private String serialNumber;
        private String brand;
        private String size;
        private TyreType tyreType;
        private String plyRating;
        private BigDecimal purchaseCost;
        private Integer tyreLifeYears;
        private BigDecimal maxLifetimeKm;
        private String notes;
    }
}
