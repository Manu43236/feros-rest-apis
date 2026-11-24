package com.feros.api.entity;

import com.feros.api.util.TimeUtil;
import com.feros.api.entity.master.SparePart;
import com.feros.api.enums.StockReferenceType;
import com.feros.api.enums.StockTransactionType;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "spare_parts_transactions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SparePartsTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "spare_part_id", nullable = false)
    private SparePart sparePart;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", nullable = false)
    private StockTransactionType transactionType;

    @Column(name = "quantity", nullable = false, columnDefinition = "DECIMAL(12,3)")
    private BigDecimal quantity;

    @Column(name = "unit_cost")
    private BigDecimal unitCost;

    @Column(name = "total_cost")
    private BigDecimal totalCost;

    @Enumerated(EnumType.STRING)
    @Column(name = "reference_type", nullable = false)
    private StockReferenceType referenceType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_part_id")
    private ServicePart servicePart;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "equipment_service_part_id")
    private EquipmentServicePart equipmentServicePart;

    // Vehicle this stock was issued against (e.g. DEF/consumable top-up). Nullable — only set for CONSUMABLE issues.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id")
    private Vehicle vehicle;

    // Originating DEF/consumable request (carries the supervisor who requested). Nullable — only set for CONSUMABLE issues.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "consumable_issue_request_id")
    private ConsumableIssueRequest consumableIssueRequest;

    @Column(name = "supplier_name")
    private String supplierName;

    @Column(name = "invoice_no")
    private String invoiceNo;

    @Column(name = "invoice_date")
    private LocalDate invoiceDate;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = TimeUtil.nowIst();
        }
    }
}
