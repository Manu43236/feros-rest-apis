package com.feros.api.dto.request;

import com.feros.api.enums.OrderShortCloseReason;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class OrderShortCloseRequest {

    @NotNull(message = "Short-close reason is required")
    private OrderShortCloseReason reason;

    // Free-text detail, used when reason = OTHER.
    private String note;
}
