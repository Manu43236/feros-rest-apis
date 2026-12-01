package com.feros.api.service;

import com.feros.api.dto.request.StockInEditRequest;
import com.feros.api.entity.SparePartsInventory;
import com.feros.api.entity.SparePartsTransaction;
import com.feros.api.entity.Tenant;
import com.feros.api.entity.master.SparePart;
import com.feros.api.enums.StockReferenceType;
import com.feros.api.enums.StockTransactionType;
import com.feros.api.exception.FerosException;
import com.feros.api.repository.SparePartsInventoryRepository;
import com.feros.api.repository.SparePartsTransactionRepository;
import com.feros.api.service.impl.InventoryServiceImpl;
import com.feros.api.util.SecurityUtil;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Covers the balance-reconciliation + negative-guard logic in editStockIn. */
class InventoryEditStockInTest {

    private static final Long TENANT = 1L;
    private static final Long TX_ID = 100L;

    private SparePartsTransaction purchaseTx(BigDecimal qty) {
        SparePart part = SparePart.builder().id(5L).build();
        return SparePartsTransaction.builder()
                .id(TX_ID).tenant(Tenant.builder().id(TENANT).build()).sparePart(part)
                .transactionType(StockTransactionType.IN).referenceType(StockReferenceType.PURCHASE)
                .quantity(qty).unitCost(BigDecimal.TEN).totalCost(BigDecimal.TEN.multiply(qty))
                .build();
    }

    private StockInEditRequest req(double qty, Double unitCost) {
        return StockInEditRequest.builder()
                .quantity(BigDecimal.valueOf(qty))
                .unitCost(unitCost == null ? null : BigDecimal.valueOf(unitCost))
                .build();
    }

    @Test
    void edit_adjustsBalanceByDelta_andRecomputesTotalCost() {
        var txRepo = mock(SparePartsTransactionRepository.class);
        var invRepo = mock(SparePartsInventoryRepository.class);
        var service = new InventoryServiceImpl(null, invRepo, null, txRepo,
                null, null, null, null, null, null, null);

        var tx = purchaseTx(new BigDecimal("4"));            // original entry = 4
        var inv = SparePartsInventory.builder().quantity(new BigDecimal("10")).build(); // on-hand = 10
        when(txRepo.findByIdAndTenantId(TX_ID, TENANT)).thenReturn(Optional.of(tx));
        when(invRepo.findByTenantIdAndSparePartId(TENANT, 5L)).thenReturn(Optional.of(inv));

        try (MockedStatic<SecurityUtil> sec = mockStatic(SecurityUtil.class)) {
            sec.when(SecurityUtil::getCurrentTenantId).thenReturn(TENANT);
            service.editStockIn(TX_ID, req(6, 20.0));        // 4 -> 6, delta +2
        }

        assertThat(inv.getQuantity()).isEqualByComparingTo("12");   // 10 + 2
        assertThat(tx.getQuantity()).isEqualByComparingTo("6");
        assertThat(tx.getTotalCost()).isEqualByComparingTo("120");  // 20 * 6
        verify(txRepo).save(tx);
    }

    @Test
    void edit_blocksWhenReductionWouldPushBalanceNegative() {
        var txRepo = mock(SparePartsTransactionRepository.class);
        var invRepo = mock(SparePartsInventoryRepository.class);
        var service = new InventoryServiceImpl(null, invRepo, null, txRepo,
                null, null, null, null, null, null, null);

        var tx = purchaseTx(new BigDecimal("10"));           // original entry = 10
        var inv = SparePartsInventory.builder().quantity(new BigDecimal("3")).build();  // only 3 left (7 issued)
        when(txRepo.findByIdAndTenantId(TX_ID, TENANT)).thenReturn(Optional.of(tx));
        when(invRepo.findByTenantIdAndSparePartId(TENANT, 5L)).thenReturn(Optional.of(inv));

        try (MockedStatic<SecurityUtil> sec = mockStatic(SecurityUtil.class)) {
            sec.when(SecurityUtil::getCurrentTenantId).thenReturn(TENANT);
            assertThatThrownBy(() -> service.editStockIn(TX_ID, req(2, null)))  // 10 -> 2, delta -8 => 3-8 = -5
                    .isInstanceOf(FerosException.class)
                    .hasMessageContaining("already been issued");
        }
        verify(invRepo, never()).save(any());
        verify(txRepo, never()).save(any());
    }

    @Test
    void edit_rejectsNonPurchaseEntry() {
        var txRepo = mock(SparePartsTransactionRepository.class);
        var service = new InventoryServiceImpl(null, null, null, txRepo,
                null, null, null, null, null, null, null);

        var tx = purchaseTx(new BigDecimal("5"));
        tx.setReferenceType(StockReferenceType.ADJUSTMENT);   // not a purchase
        when(txRepo.findByIdAndTenantId(TX_ID, TENANT)).thenReturn(Optional.of(tx));

        try (MockedStatic<SecurityUtil> sec = mockStatic(SecurityUtil.class)) {
            sec.when(SecurityUtil::getCurrentTenantId).thenReturn(TENANT);
            assertThatThrownBy(() -> service.editStockIn(TX_ID, req(5, null)))
                    .isInstanceOf(FerosException.class)
                    .hasMessageContaining("purchase stock-in");
        }
    }
}
