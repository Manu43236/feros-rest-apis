package com.feros.api.util;

import com.feros.api.entity.Lr;
import com.feros.api.entity.Order;
import com.feros.api.enums.BillingOn;
import com.feros.api.enums.FreightRateType;

import java.math.BigDecimal;

/**
 * Freight amount for a single LR, derived from its order's rate type and the
 * billing weight. Single source of truth shared by invoice creation and the LR
 * response mapping (which the invoice-creation preview sums client-side).
 */
public final class FreightUtil {

    private FreightUtil() {}

    public static BigDecimal calculateFreight(Lr lr, Order order) {
        if (order.getFreightRate() == null) return BigDecimal.ZERO;

        BigDecimal billingWeight;
        if (order.getBillingOn() == BillingOn.DELIVERED_WEIGHT) {
            billingWeight = lr.getDeliveredWeight() != null ? lr.getDeliveredWeight() : lr.getLoadedWeight();
        } else {
            billingWeight = lr.getLoadedWeight() != null ? lr.getLoadedWeight() : lr.getAllocatedWeight();
        }
        if (billingWeight == null) billingWeight = lr.getAllocatedWeight();

        if (order.getFreightRateType() == FreightRateType.PER_TON) {
            return billingWeight != null ? order.getFreightRate().multiply(billingWeight) : BigDecimal.ZERO;
        } else if (order.getFreightRateType() == FreightRateType.PER_TRIP) {
            return order.getFreightRate();
        } else {
            // PER_KM — use route distance if available
            if (order.getRoute() != null && order.getRoute().getDistanceInKm() != null) {
                return order.getFreightRate().multiply(order.getRoute().getDistanceInKm());
            }
            return order.getFreightRate();
        }
    }
}
