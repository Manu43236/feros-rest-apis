package com.feros.api.enums;

/** Why an order was completed below its booked quantity. */
public enum OrderShortCloseReason {
    CLIENT_CLOSED_BALANCE,
    SHORTAGE,
    CANCELLED_REMAINDER,
    OTHER
}
