package com.feros.api.service;

import com.feros.api.entity.Order;
import com.feros.api.enums.FreightRateType;
import com.feros.api.enums.OrderShortCloseReason;
import com.feros.api.service.impl.OrderServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the money rule behind short-close: a PER_TON order bills on booked weight normally,
 * but on delivered weight once short-closed. Exercises the real {@code computeOrderValue}.
 */
class OrderShortCloseValueTest {

    // Instantiate OrderServiceImpl with all-null deps — computeOrderValue only reads its Order arg.
    private static BigDecimal computeOrderValue(Order o) throws Exception {
        Constructor<?> ctor = OrderServiceImpl.class.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        Object[] args = new Object[ctor.getParameterCount()]; // all null
        Object service = ctor.newInstance(args);
        Method m = OrderServiceImpl.class.getDeclaredMethod("computeOrderValue", Order.class);
        m.setAccessible(true);
        return (BigDecimal) m.invoke(service, o);
    }

    private static Order perTonOrder(String rate, String booked, String delivered, OrderShortCloseReason reason) {
        return Order.builder()
                .freightRateType(FreightRateType.PER_TON)
                .freightRate(new BigDecimal(rate))
                .totalWeight(new BigDecimal(booked))
                .totalWeightFulfilled(new BigDecimal(delivered))
                .shortCloseReason(reason)
                .build();
    }

    @Test
    @DisplayName("normal order bills on booked weight: 100 x 100t = 10,000")
    void normalBillsOnBooked() throws Exception {
        assertThat(computeOrderValue(perTonOrder("100", "100", "80", null)))
                .isEqualByComparingTo("10000");
    }

    @Test
    @DisplayName("short-closed order bills on delivered weight: 100 x 80t = 8,000")
    void shortClosedBillsOnDelivered() throws Exception {
        assertThat(computeOrderValue(perTonOrder("100", "100", "80", OrderShortCloseReason.CLIENT_CLOSED_BALANCE)))
                .isEqualByComparingTo("8000");
    }
}
