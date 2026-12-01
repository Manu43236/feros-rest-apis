package com.feros.api.service;

import com.feros.api.dto.request.AssignStaffRequest;
import com.feros.api.dto.request.AssignVehicleRequest;
import com.feros.api.dto.request.OrderRequest;
import com.feros.api.dto.request.OrderPaymentRequest;
import com.feros.api.dto.response.OrderResponse;
import com.feros.api.dto.response.OrderSettlementResponse;
import com.feros.api.dto.response.StaffAllocationResponse;
import com.feros.api.dto.response.VehicleAllocationResponse;
import com.feros.api.dto.response.VehicleAssignmentHistoryResponse;
import com.feros.api.enums.OrderPaymentStatus;
import com.feros.api.enums.OrderStatus;
import org.springframework.data.domain.Page;

import java.util.List;

public interface OrderService {
    OrderResponse createOrder(OrderRequest request);
    OrderResponse getOrderById(Long id);
    Page<OrderResponse> getAllOrders(int page, int size, String search, OrderStatus status, Boolean live, Boolean isPol);
    OrderResponse updateOrder(Long id, OrderRequest request);
    void cancelOrder(Long id);
    VehicleAllocationResponse assignVehicle(Long orderId, AssignVehicleRequest request);
    void unassignVehicle(Long orderId, Long allocationId);
    StaffAllocationResponse assignStaff(Long orderId, AssignStaffRequest request);
    void unassignStaff(Long orderId, Long staffAllocationId);
    OrderResponse updateOrderStatus(Long id, OrderStatus status);
    OrderResponse shortCloseOrder(Long id, com.feros.api.dto.request.OrderShortCloseRequest request);
    OrderResponse forceDeliverOrder(Long id);
    OrderResponse updatePaymentStatus(Long id, OrderPaymentStatus paymentStatus);
    List<VehicleAssignmentHistoryResponse> getVehicleAllocationHistory(Long vehicleId);
    List<VehicleAssignmentHistoryResponse> getAllVehicleAllocationHistory();

    // Order-level settlement ledger (advance / payment / deduction) — V1 enhancement
    OrderSettlementResponse getOrderSettlement(Long orderId);
    OrderSettlementResponse addOrderPayment(Long orderId, OrderPaymentRequest request);
    OrderSettlementResponse deleteOrderPayment(Long orderId, Long paymentId);
}
