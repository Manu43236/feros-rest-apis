package com.feros.api.service.impl;

import com.feros.api.util.TimeUtil;
import com.feros.api.dto.request.AssignStaffRequest;
import com.feros.api.dto.request.AssignVehicleRequest;
import com.feros.api.dto.request.OrderRequest;
import com.feros.api.dto.request.OrderPaymentRequest;
import com.feros.api.dto.response.OrderResponse;
import com.feros.api.dto.response.OrderPaymentResponse;
import com.feros.api.dto.response.OrderSettlementResponse;
import com.feros.api.dto.response.StaffAllocationResponse;
import com.feros.api.dto.response.VehicleAllocationResponse;
import com.feros.api.dto.response.VehicleAssignmentHistoryResponse;
import com.feros.api.entity.*;
import com.feros.api.entity.master.City;
import com.feros.api.entity.master.MaterialType;
import com.feros.api.entity.master.State;
import com.feros.api.enums.AttendanceApprovalStatus;
import com.feros.api.enums.BillingOn;
import com.feros.api.enums.FreightRateType;
import com.feros.api.enums.RoleName;
import com.feros.api.enums.LrStatus;
import com.feros.api.enums.OrderPaymentStatus;
import com.feros.api.enums.OrderPaymentType;
import com.feros.api.enums.DeductionReason;
import com.feros.api.enums.PaymentMode;
import com.feros.api.enums.OrderStatus;
import com.feros.api.enums.StaffAllocationStatus;
import com.feros.api.enums.VehicleAllocationStatus;
import com.feros.api.enums.VehicleStatusType;
import com.feros.api.exception.FerosException;
import com.feros.api.repository.*;
import com.feros.api.repository.LrRepository;
import com.feros.api.repository.InvoiceLrRepository;
import com.feros.api.dto.response.AllocationSummaryResponse;
import com.feros.api.service.NotificationService;
import com.feros.api.service.NumberGeneratorService;
import com.feros.api.service.OrderService;
import com.feros.api.enums.NotificationType;
import com.feros.api.util.NumberUtil;
import com.feros.api.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private final OrderRepository orderRepository;
    private final OrderVehicleAllocationRepository vehicleAllocationRepository;
    private final OrderStaffAllocationRepository staffAllocationRepository;
    private final com.feros.api.service.StaffAssignmentGuard staffAssignmentGuard;
    private final TenantRepository tenantRepository;
    private final ClientRepository clientRepository;
    private final MaterialTypeRepository materialTypeRepository;
    private final CityRepository cityRepository;
    private final StateRepository stateRepository;
    private final RouteRepository routeRepository;
    private final VehicleRepository vehicleRepository;
    private final VehicleStatusRepository vehicleStatusRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final LrRepository lrRepository;
    private final InvoiceLrRepository invoiceLrRepository;
    private final AttendanceRepository attendanceRepository;
    private final VehicleStaffAssignmentRepository vehicleStaffAssignmentRepository;
    private final NotificationService notificationService;
    private final NumberGeneratorService numberGenerator;
    private final OrderPaymentRepository orderPaymentRepository;
    private final com.feros.api.service.OrderItemService orderItemService;
    private final com.feros.api.repository.UnitRepository unitRepository;

    private Long getCurrentTenantId() {
        return SecurityUtil.getCurrentTenantId();
    }

    private Tenant getCurrentTenant() {
        return tenantRepository.findByIdAndIsActiveTrue(getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Tenant not found", HttpStatus.NOT_FOUND));
    }

    private User getCurrentUser() {
        return userRepository.findById(SecurityUtil.getCurrentUserId())
                .orElseThrow(() -> new FerosException("User not found", HttpStatus.NOT_FOUND));
    }

    private void setVehicleStatus(Vehicle vehicle, VehicleStatusType type) {
        vehicleStatusRepository.findByStatusTypeAndIsActiveTrue(type)
                .ifPresent(status -> {
                    vehicle.setCurrentStatus(status);
                    vehicleRepository.save(vehicle);
                });
    }

    /** Resolves materialType from either a known ID or a free-text custom name ("Other"). */
    private MaterialType resolveMaterialType(OrderRequest request) {
        if (request.getMaterialTypeId() != null) {
            return materialTypeRepository.findById(request.getMaterialTypeId())
                    .orElseThrow(() -> new FerosException("Material type not found", HttpStatus.NOT_FOUND));
        }
        if (request.getCustomMaterialName() != null && !request.getCustomMaterialName().isBlank()) {
            String name = request.getCustomMaterialName().trim();
            return materialTypeRepository.findByNameIgnoreCase(name)
                    .orElseGet(() -> materialTypeRepository.save(
                            MaterialType.builder().name(name).isActive(true).build()));
        }
        throw new FerosException("Material type is required", HttpStatus.BAD_REQUEST);
    }

    private String generateOrderNumber(Tenant tenant) {
        return numberGenerator.generateFY(tenant.getId(), NumberUtil.Type.ORD);
    }

    @Override
    @Transactional
    public OrderResponse createOrder(OrderRequest request) {
        Tenant tenant = getCurrentTenant();
        User createdBy = getCurrentUser();

        Client client = clientRepository
                .findByIdAndTenantIdAndIsActiveTrue(request.getClientId(), tenant.getId())
                .orElseThrow(() -> new FerosException("Client not found", HttpStatus.NOT_FOUND));

        // Multi-material: primary material = first manifest line; otherwise the single material field.
        boolean multi = orderItemService.isMulti(request.getIsMultiMaterial(), request.getItems());
        MaterialType materialType = multi
                ? orderItemService.primaryMaterial(request.getItems())
                : resolveMaterialType(request);

        City sourceCity = cityRepository.findById(request.getSourceCityId())
                .orElseThrow(() -> new FerosException("Source city not found", HttpStatus.NOT_FOUND));

        State sourceState = stateRepository.findById(request.getSourceStateId())
                .orElseThrow(() -> new FerosException("Source state not found", HttpStatus.NOT_FOUND));

        City destinationCity = cityRepository.findById(request.getDestinationCityId())
                .orElseThrow(() -> new FerosException("Destination city not found", HttpStatus.NOT_FOUND));

        State destinationState = stateRepository.findById(request.getDestinationStateId())
                .orElseThrow(() -> new FerosException("Destination state not found", HttpStatus.NOT_FOUND));

        Order order = Order.builder()
                .tenant(tenant)
                .orderNumber(generateOrderNumber(tenant))
                .orderDate(request.getOrderDate() != null ? request.getOrderDate() : TimeUtil.today())
                .expectedDeliveryDate(request.getExpectedDeliveryDate())
                .createdBy(createdBy)
                .client(client)
                .consignorClient(resolveClientOrNull(request.getConsignorClientId(), tenant.getId()))
                .consigneeClient(resolveClientOrNull(request.getConsigneeClientId(), tenant.getId()))
                .billingPartyClient(resolveClientOrNull(request.getBillingPartyClientId(), tenant.getId()))
                .materialType(materialType)
                .totalWeight(request.getTotalWeight())
                .unit(resolveUnitOrNull(request.getUnitId()))
                .totalWeightFulfilled(BigDecimal.ZERO)
                .sourceAddress(request.getSourceAddress())
                .sourceCity(sourceCity)
                .sourceState(sourceState)
                .destinationAddress(request.getDestinationAddress())
                .destinationCity(destinationCity)
                .destinationState(destinationState)
                .freightRateType(request.getFreightRateType())
                .freightRate(request.getFreightRate())
                .billingOn(request.getBillingOn() != null ? request.getBillingOn() : BillingOn.LOADED_WEIGHT)
                .orderStatus(OrderStatus.PENDING)
                .specialInstructions(request.getSpecialInstructions())
                .remarks(request.getRemarks())
                .isPol(false)
                .isMultiMaterial(multi)
                .isActive(true)
                .build();

        if (request.getRouteId() != null)
            order.setRoute(routeRepository.findByIdAndTenantId(request.getRouteId(), tenant.getId())
                    .orElseThrow(() -> new FerosException("Route not found", HttpStatus.NOT_FOUND)));

        order.setTotalFreightAmount(computeOrderValue(order));

        Order savedOrder = orderRepository.save(order);
        if (multi) orderItemService.replaceItems(savedOrder, tenant, request.getItems());
        notificationService.sendToRoles(savedOrder.getTenant(), List.of(RoleName.SUPERVISOR, RoleName.OFFICE_STAFF, RoleName.ADMIN),
                NotificationType.ORDER_CREATED,
                "New Order Created",
                "Order " + savedOrder.getOrderNumber() + " from " + savedOrder.getSourceCity().getName() + " to " + savedOrder.getDestinationCity().getName() + " is ready for vehicle assignment.",
                Map.of("type", "NEW_ORDER", "orderId", String.valueOf(savedOrder.getId())));
        return mapToOrderResponse(savedOrder);
    }

    @Override
    public OrderResponse getOrderById(Long id) {
        return mapToOrderResponse(orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND)));
    }

    @Override
    public Page<OrderResponse> getAllOrders(int page, int size, String search, OrderStatus status, Boolean live, Boolean isPol) {
        Long tenantId = getCurrentTenantId();
        String role = SecurityUtil.getCurrentRole();

        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));

        Specification<Order> spec = buildOrderSpec(tenantId, role, search, status, live, isPol);
        return orderRepository.findAll(spec, pageable).map(this::mapToOrderResponse);
    }

    // Orders that are still in play — not delivered, completed, or cancelled.
    private static final java.util.List<OrderStatus> CLOSED_STATUSES =
        java.util.List.of(OrderStatus.DELIVERED, OrderStatus.COMPLETED, OrderStatus.CANCELLED);

    private Specification<Order> buildOrderSpec(Long tenantId, String role, String search, OrderStatus status, Boolean live, Boolean isPol) {
        return (root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();

            predicates.add(cb.equal(root.get("tenant").get("id"), tenantId));
            predicates.add(cb.isTrue(root.get("isActive")));

            // DRIVER / CLEANER only see orders they are staff-allocated on
            if (("DRIVER".equals(role) || "CLEANER".equals(role)) && query != null) {
                Long userId = SecurityUtil.getCurrentUserId();
                var sub = query.subquery(Long.class);
                var saRoot = sub.from(com.feros.api.entity.OrderStaffAllocation.class);
                sub.select(saRoot.get("order").get("id"))
                   .where(cb.equal(saRoot.get("user").get("id"), userId),
                          cb.isTrue(saRoot.get("isActive")));
                predicates.add(root.get("id").in(sub));
            }

            if (status != null) {
                predicates.add(cb.equal(root.get("orderStatus"), status));
            }

            if (Boolean.TRUE.equals(live)) {
                predicates.add(cb.not(root.get("orderStatus").in(CLOSED_STATUSES)));
            }

            if (Boolean.TRUE.equals(isPol)) {
                predicates.add(cb.isTrue(root.get("isPol")));
            }

            if (search != null && !search.isBlank()) {
                String like = "%" + search.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                    cb.like(cb.lower(root.get("orderNumber")), like),
                    cb.like(cb.lower(root.join("client", jakarta.persistence.criteria.JoinType.LEFT).get("clientName")), like),
                    cb.like(cb.lower(root.join("sourceCity", jakarta.persistence.criteria.JoinType.LEFT).get("name")), like),
                    cb.like(cb.lower(root.join("destinationCity", jakarta.persistence.criteria.JoinType.LEFT).get("name")), like)
                ));
            }

            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    }

    @Override
    @Transactional
    public OrderResponse updateOrderStatus(Long id, OrderStatus status) {
        Order order = orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        String role = SecurityUtil.getCurrentRole();
        if ("DRIVER".equals(role) || "CLEANER".equals(role)) {
            if (status != OrderStatus.IN_TRANSIT && status != OrderStatus.DELIVERED) {
                throw new FerosException("Drivers can only update status to IN_TRANSIT or DELIVERED",
                        HttpStatus.FORBIDDEN);
            }
        }

        if (status == OrderStatus.COMPLETED) {
            List<com.feros.api.entity.Lr> activeLrs = lrRepository.findByOrderIdAndIsActiveTrue(id);
            boolean hasInTransitLr = activeLrs.stream().anyMatch(lr ->
                    lr.getLrStatus() == com.feros.api.enums.LrStatus.IN_TRANSIT
                    || lr.getLrStatus() == com.feros.api.enums.LrStatus.WEIGHT_LOADED
                    || lr.getLrStatus() == com.feros.api.enums.LrStatus.CREATED);
            if (hasInTransitLr) {
                throw new FerosException(
                        "Cannot mark order as complete — one or more LRs are still in transit or not yet delivered",
                        HttpStatus.BAD_REQUEST);
            }
        }

        if (status == OrderStatus.CANCELLED) {
            List<com.feros.api.entity.Lr> activeLrs = lrRepository.findByOrderIdAndIsActiveTrue(id);
            boolean hasNonCancellableLr = activeLrs.stream().anyMatch(lr ->
                    lr.getLrStatus() == com.feros.api.enums.LrStatus.DELIVERED
                    || lr.getLrStatus() == com.feros.api.enums.LrStatus.IN_TRANSIT
                    || lr.getLrStatus() == com.feros.api.enums.LrStatus.WEIGHT_LOADED);
            if (hasNonCancellableLr) {
                throw new FerosException(
                        "Cannot cancel order — one or more LRs are already delivered or in transit",
                        HttpStatus.BAD_REQUEST);
            }
        }

        if (status == OrderStatus.CANCELLED) {
            List<OrderVehicleAllocation> vehicleAllocations =
                    vehicleAllocationRepository.findByOrderIdAndIsActiveTrue(order.getId());
            for (OrderVehicleAllocation va : vehicleAllocations) {
                List<OrderStaffAllocation> staffAllocations =
                        staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(va.getId());
                for (OrderStaffAllocation sa : staffAllocations) {
                    sa.setAllocationStatus(StaffAllocationStatus.CANCELLED);
                    sa.setIsActive(false);
                }
                staffAllocationRepository.saveAll(staffAllocations);
                for (OrderStaffAllocation sa : staffAllocations) {
                    notificationService.sendToUser(order.getTenant(), sa.getUser(), NotificationType.TRIP_UNASSIGNED,
                            "Order Cancelled",
                            "Order " + order.getOrderNumber() + " has been cancelled. Your trip assignment has been removed.");
                }
                va.setAllocationStatus(VehicleAllocationStatus.CANCELLED);
                va.setIsActive(false);
                setVehicleStatus(va.getVehicle(), VehicleStatusType.AVAILABLE);
            }
            vehicleAllocationRepository.saveAll(vehicleAllocations);
        }

        order.setOrderStatus(status);
        return mapToOrderResponse(orderRepository.save(order));
    }

    @Override
    @Transactional
    public OrderResponse shortCloseOrder(Long id, com.feros.api.dto.request.OrderShortCloseRequest request) {
        Order order = orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        if (order.getOrderStatus() == OrderStatus.CANCELLED || order.getOrderStatus() == OrderStatus.COMPLETED) {
            throw new FerosException("Order is already " + order.getOrderStatus(), HttpStatus.BAD_REQUEST);
        }

        BigDecimal booked = order.getTotalWeight() != null ? order.getTotalWeight() : BigDecimal.ZERO;
        BigDecimal delivered = order.getTotalWeightFulfilled() != null ? order.getTotalWeightFulfilled() : BigDecimal.ZERO;
        if (delivered.compareTo(booked) >= 0) {
            throw new FerosException("Nothing to short-close — delivered quantity meets the booked quantity. Use Complete instead.",
                    HttpStatus.BAD_REQUEST);
        }

        // Same guard as COMPLETED: no LR may still be mid-trip.
        List<com.feros.api.entity.Lr> activeLrs = lrRepository.findByOrderIdAndIsActiveTrue(id);
        boolean hasInTransitLr = activeLrs.stream().anyMatch(lr ->
                lr.getLrStatus() == com.feros.api.enums.LrStatus.IN_TRANSIT
                || lr.getLrStatus() == com.feros.api.enums.LrStatus.WEIGHT_LOADED
                || lr.getLrStatus() == com.feros.api.enums.LrStatus.CREATED);
        if (hasInTransitLr) {
            throw new FerosException(
                    "Cannot short-close — one or more LRs are still in transit or not yet delivered",
                    HttpStatus.BAD_REQUEST);
        }

        order.setShortCloseReason(request.getReason());
        order.setShortCloseNote(request.getNote());
        order.setOrderStatus(OrderStatus.COMPLETED);
        // Value now bills on delivered weight (computeOrderValue honours shortCloseReason).
        order.setTotalFreightAmount(computeOrderValue(order));
        return mapToOrderResponse(orderRepository.save(order));
    }

    @Override
    @Transactional
    public OrderResponse forceDeliverOrder(Long id) {
        Order order = orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        // Guard: all existing (non-cancelled) LRs must be DELIVERED
        List<com.feros.api.entity.Lr> activeLrs = lrRepository.findByOrderIdAndIsActiveTrue(id);
        boolean hasUndeliveredLr = activeLrs.stream()
                .anyMatch(lr -> lr.getLrStatus() != com.feros.api.enums.LrStatus.CANCELLED
                             && lr.getLrStatus() != com.feros.api.enums.LrStatus.DELIVERED);
        if (hasUndeliveredLr) {
            throw new FerosException(
                "Cannot mark order as delivered — one or more LRs are not yet delivered",
                HttpStatus.BAD_REQUEST);
        }

        order.setOrderStatus(OrderStatus.DELIVERED);
        return mapToOrderResponse(orderRepository.save(order));
    }

    @Override
    @Transactional
    public OrderResponse updateOrder(Long id, OrderRequest request) {
        Order order = orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        if (order.getOrderStatus() != OrderStatus.PENDING && !SecurityUtil.isSuperAdminOrImpersonating() && !SecurityUtil.isAdmin()) {
            throw new FerosException("Only PENDING orders can be updated", HttpStatus.BAD_REQUEST);
        }

        Client client = clientRepository
                .findByIdAndTenantIdAndIsActiveTrue(request.getClientId(), getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Client not found", HttpStatus.NOT_FOUND));

        boolean multi = orderItemService.isMulti(request.getIsMultiMaterial(), request.getItems());
        MaterialType materialType = multi
                ? orderItemService.primaryMaterial(request.getItems())
                : resolveMaterialType(request);

        City sourceCity = cityRepository.findById(request.getSourceCityId())
                .orElseThrow(() -> new FerosException("Source city not found", HttpStatus.NOT_FOUND));

        State sourceState = stateRepository.findById(request.getSourceStateId())
                .orElseThrow(() -> new FerosException("Source state not found", HttpStatus.NOT_FOUND));

        City destinationCity = cityRepository.findById(request.getDestinationCityId())
                .orElseThrow(() -> new FerosException("Destination city not found", HttpStatus.NOT_FOUND));

        State destinationState = stateRepository.findById(request.getDestinationStateId())
                .orElseThrow(() -> new FerosException("Destination state not found", HttpStatus.NOT_FOUND));

        order.setClient(client);
        order.setConsignorClient(resolveClientOrNull(request.getConsignorClientId(), getCurrentTenantId()));
        order.setConsigneeClient(resolveClientOrNull(request.getConsigneeClientId(), getCurrentTenantId()));
        order.setBillingPartyClient(resolveClientOrNull(request.getBillingPartyClientId(), getCurrentTenantId()));
        order.setMaterialType(materialType);
        order.setIsMultiMaterial(multi);
        order.setTotalWeight(request.getTotalWeight());
        order.setUnit(resolveUnitOrNull(request.getUnitId()));
        order.setExpectedDeliveryDate(request.getExpectedDeliveryDate());
        order.setSourceAddress(request.getSourceAddress());
        order.setSourceCity(sourceCity);
        order.setSourceState(sourceState);
        order.setDestinationAddress(request.getDestinationAddress());
        order.setDestinationCity(destinationCity);
        order.setDestinationState(destinationState);
        order.setFreightRateType(request.getFreightRateType());
        order.setFreightRate(request.getFreightRate());
        order.setSpecialInstructions(request.getSpecialInstructions());
        order.setRemarks(request.getRemarks());

        if (request.getBillingOn() != null) order.setBillingOn(request.getBillingOn());
        if (request.getRouteId() != null)
            order.setRoute(routeRepository.findByIdAndTenantId(request.getRouteId(), getCurrentTenantId())
                    .orElseThrow(() -> new FerosException("Route not found", HttpStatus.NOT_FOUND)));

        order.setTotalFreightAmount(computeOrderValue(order));

        Order saved = orderRepository.save(order);
        if (multi) orderItemService.replaceItems(saved, saved.getTenant(), request.getItems());
        else orderItemService.clearItems(saved);

        return mapToOrderResponse(saved);
    }

    @Override
    @Transactional
    public void cancelOrder(Long id) {
        Order order = orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        // Guard: block cancel if any LR is already in transit or delivered
        List<com.feros.api.entity.Lr> activeLrs = lrRepository.findByOrderIdAndIsActiveTrue(order.getId());
        boolean hasNonCancellableLr = activeLrs.stream().anyMatch(lr ->
                lr.getLrStatus() == LrStatus.IN_TRANSIT
                || lr.getLrStatus() == LrStatus.WEIGHT_LOADED
                || lr.getLrStatus() == LrStatus.DELIVERED);
        if (hasNonCancellableLr) {
            throw new FerosException(
                    "Cannot cancel order — one or more LRs are already in transit or delivered",
                    HttpStatus.BAD_REQUEST);
        }

        // Cancel and release all vehicle allocations
        List<OrderVehicleAllocation> vehicleAllocations =
                vehicleAllocationRepository.findByOrderIdAndIsActiveTrue(order.getId());
        for (OrderVehicleAllocation va : vehicleAllocations) {
            // Cancel all staff allocations linked to this vehicle allocation
            List<OrderStaffAllocation> staffAllocations =
                    staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(va.getId());
            for (OrderStaffAllocation sa : staffAllocations) {
                sa.setAllocationStatus(StaffAllocationStatus.CANCELLED);
                sa.setIsActive(false);
            }
            staffAllocationRepository.saveAll(staffAllocations);
            for (OrderStaffAllocation sa : staffAllocations) {
                notificationService.sendToUser(order.getTenant(), sa.getUser(), NotificationType.TRIP_UNASSIGNED,
                        "Order Cancelled",
                        "Order " + order.getOrderNumber() + " has been cancelled. Your trip assignment has been removed.");
            }

            va.setAllocationStatus(VehicleAllocationStatus.CANCELLED);
            va.setIsActive(false);

            // Restore vehicle status → AVAILABLE
            setVehicleStatus(va.getVehicle(), VehicleStatusType.AVAILABLE);
        }
        vehicleAllocationRepository.saveAll(vehicleAllocations);

        // Cancel all LRs linked to this order
        List<com.feros.api.entity.Lr> lrs = lrRepository.findByOrderIdAndIsActiveTrue(order.getId());
        for (com.feros.api.entity.Lr lr : lrs) {
            lr.setLrStatus(com.feros.api.enums.LrStatus.CANCELLED);
            lr.setIsActive(false);
        }
        lrRepository.saveAll(lrs);

        order.setOrderStatus(OrderStatus.CANCELLED);
        orderRepository.save(order);
    }

    @Override
    @Transactional
    public VehicleAllocationResponse assignVehicle(Long orderId, AssignVehicleRequest request) {
        Long tenantId = getCurrentTenantId();

        Order order = orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(orderId, tenantId)
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        if (order.getOrderStatus() == OrderStatus.CANCELLED ||
                order.getOrderStatus() == OrderStatus.DELIVERED ||
                order.getOrderStatus() == OrderStatus.COMPLETED) {
            throw new FerosException("Cannot assign vehicle to a " +
                    order.getOrderStatus() + " order", HttpStatus.BAD_REQUEST);
        }

        if (vehicleAllocationRepository.existsActiveInProgressAllocation(
                orderId, request.getVehicleId())) {
            throw new FerosException("Vehicle already assigned to this order", HttpStatus.CONFLICT);
        }

        if (lrRepository.existsInTransitLrForVehicle(request.getVehicleId())) {
            throw new FerosException(
                    "Vehicle is currently on a trip and cannot be assigned to another order",
                    HttpStatus.CONFLICT);
        }

        if (request.getExpectedLoadDate() != null && request.getExpectedDeliveryDate() != null &&
                vehicleAllocationRepository.existsVehicleConflict(
                        request.getVehicleId(), request.getExpectedLoadDate(), request.getExpectedDeliveryDate())) {
            throw new FerosException(
                    "Vehicle is already assigned to another order during this date range",
                    HttpStatus.CONFLICT);
        }

        Vehicle vehicle = vehicleRepository
                .findByIdAndTenantIdAndIsActiveTrue(request.getVehicleId(), tenantId)
                .orElseThrow(() -> new FerosException("Vehicle not found", HttpStatus.NOT_FOUND));

        if (vehicle.getCurrentStatus() != null &&
                (vehicle.getCurrentStatus().getStatusType() == VehicleStatusType.IN_REPAIR ||
                 vehicle.getCurrentStatus().getStatusType() == VehicleStatusType.IN_SERVICE ||
                 vehicle.getCurrentStatus().getStatusType() == VehicleStatusType.BREAKDOWN)) {
            throw new FerosException(
                "Cannot assign vehicle — it is currently marked as " +
                vehicle.getCurrentStatus().getName() + ". Resolve the issue first.",
                HttpStatus.CONFLICT);
        }

        // Validate allocated quantity doesn't exceed 1.5x vehicle capacity — only meaningful
        // when the order is measured in Tons (vehicle capacity is expressed in tons). For
        // other units (bags, litres, packets…) the capacity comparison is skipped.
        boolean unitIsTons = order.getUnit() == null
                || "Tons".equalsIgnoreCase(order.getUnit().getName());
        if (unitIsTons && vehicle.getCapacityInTons() != null) {
            BigDecimal maxAllowed = vehicle.getCapacityInTons()
                    .multiply(new BigDecimal("1.5"));
            if (request.getAllocatedWeight().compareTo(maxAllowed) > 0) {
                throw new FerosException(
                        "Allocated weight (" + request.getAllocatedWeight() +
                        "T) exceeds 1.5x vehicle capacity (" + vehicle.getCapacityInTons() +
                        "T × 1.5 = " + maxAllowed + "T)", HttpStatus.BAD_REQUEST);
            }
        }

        // Validate allocated quantity doesn't exceed remaining order quantity (unit-agnostic)
        BigDecimal remaining = order.getTotalWeight().subtract(order.getTotalWeightFulfilled());
        if (request.getAllocatedWeight().compareTo(remaining) > 0) {
            String u = order.getUnitLabel();
            throw new FerosException(
                    "Allocated quantity (" + request.getAllocatedWeight() + " " + u +
                    ") exceeds remaining (" + remaining + " " + u + ")", HttpStatus.BAD_REQUEST);
        }

        OrderVehicleAllocation allocation = OrderVehicleAllocation.builder()
                .tenant(tenantRepository.findByIdAndIsActiveTrue(tenantId).orElseThrow())
                .order(order)
                .vehicle(vehicle)
                .allocatedWeight(request.getAllocatedWeight())
                .expectedLoadDate(request.getExpectedLoadDate())
                .expectedDeliveryDate(request.getExpectedDeliveryDate())
                .allocationStatus(VehicleAllocationStatus.ALLOCATED)
                .remarks(request.getRemarks())
                .allocatedBy(getCurrentUser())
                .isActive(true)
                .build();

        vehicleAllocationRepository.save(allocation);

        // Auto-assign vehicle's current driver/cleaner to this order allocation
        User currentDriver = vehicle.getCurrentDriver();
        User currentCleaner = vehicle.getCurrentCleaner();
        User actor = getCurrentUser();
        if (currentDriver != null) {
            roleRepository.findByName(RoleName.DRIVER).ifPresent(driverRole ->
                staffAllocationRepository.save(OrderStaffAllocation.builder()
                        .tenant(allocation.getTenant())
                        .order(order)
                        .vehicleAllocation(allocation)
                        .user(currentDriver)
                        .role(driverRole)
                        .allocationStatus(StaffAllocationStatus.ALLOCATED)
                        .expectedStartDate(request.getExpectedLoadDate())
                        .expectedEndDate(request.getExpectedDeliveryDate())
                        .allocatedBy(actor)
                        .build())
            );
        }
        if (currentCleaner != null) {
            roleRepository.findByName(RoleName.CLEANER).ifPresent(cleanerRole ->
                staffAllocationRepository.save(OrderStaffAllocation.builder()
                        .tenant(allocation.getTenant())
                        .order(order)
                        .vehicleAllocation(allocation)
                        .user(currentCleaner)
                        .role(cleanerRole)
                        .allocationStatus(StaffAllocationStatus.ALLOCATED)
                        .expectedStartDate(request.getExpectedLoadDate())
                        .expectedEndDate(request.getExpectedDeliveryDate())
                        .allocatedBy(actor)
                        .build())
            );
        }

        // Update vehicle status → ASSIGNED
        setVehicleStatus(vehicle, VehicleStatusType.ASSIGNED);

        // Update order weight fulfilled and status
        BigDecimal newFulfilled = order.getTotalWeightFulfilled()
                .add(request.getAllocatedWeight());
        order.setTotalWeightFulfilled(newFulfilled);

        if (newFulfilled.compareTo(order.getTotalWeight()) >= 0) {
            order.setOrderStatus(OrderStatus.FULLY_ASSIGNED);
        } else {
            // Don't downgrade if order already has deliveries in progress
            boolean hasActiveDelivery = order.getOrderStatus() == OrderStatus.PARTIALLY_DELIVERED
                    || order.getOrderStatus() == OrderStatus.IN_TRANSIT;
            if (!hasActiveDelivery) {
                order.setOrderStatus(OrderStatus.PARTIALLY_ASSIGNED);
            }
        }
        orderRepository.save(order);

        return mapToVehicleAllocationResponse(allocation);
    }

    @Override
    @Transactional
    public void unassignVehicle(Long orderId, Long allocationId) {
        Long tenantId = getCurrentTenantId();

        Order order = orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(orderId, tenantId)
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        OrderVehicleAllocation allocation = vehicleAllocationRepository
                .findByIdAndTenantIdAndIsActiveTrue(allocationId, tenantId)
                .orElseThrow(() -> new FerosException("Vehicle allocation not found", HttpStatus.NOT_FOUND));

        if (!allocation.getOrder().getId().equals(orderId)) {
            throw new FerosException("Allocation does not belong to this order", HttpStatus.BAD_REQUEST);
        }

        if (allocation.getAllocationStatus() != VehicleAllocationStatus.ALLOCATED) {
            throw new FerosException(
                    "Cannot unassign vehicle — allocation is already " + allocation.getAllocationStatus(),
                    HttpStatus.BAD_REQUEST);
        }

        if (lrRepository.existsByVehicleAllocationIdAndLrStatusNot(allocationId, LrStatus.CANCELLED)) {
            throw new FerosException(
                    "Cannot unassign vehicle — an LR has already been created for this allocation",
                    HttpStatus.CONFLICT);
        }

        // Guard: block unassign if any staff is IN_TRANSIT on this vehicle
        List<OrderStaffAllocation> linkedStaff =
                staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(allocation.getId());
        boolean anyInTransit = linkedStaff.stream()
                .anyMatch(sa -> sa.getAllocationStatus() == StaffAllocationStatus.IN_TRANSIT);
        if (anyInTransit) {
            throw new FerosException(
                    "Cannot unassign vehicle — staff is currently in transit on this vehicle",
                    HttpStatus.CONFLICT);
        }

        // Cancel all staff allocations linked to this vehicle allocation
        for (OrderStaffAllocation sa : linkedStaff) {
            sa.setAllocationStatus(StaffAllocationStatus.CANCELLED);
            sa.setIsActive(false);
        }
        staffAllocationRepository.saveAll(linkedStaff);
        String unassignedVehicleReg = allocation.getVehicle().getRegistrationNumber();
        for (OrderStaffAllocation sa : linkedStaff) {
            notificationService.sendToUser(order.getTenant(), sa.getUser(), NotificationType.TRIP_UNASSIGNED,
                    "Vehicle Unassigned",
                    "Vehicle " + unassignedVehicleReg + " has been removed from Order " + order.getOrderNumber() + ". Your trip assignment has been removed.");
        }

        // Deduct the allocated weight from order
        BigDecimal newFulfilled = order.getTotalWeightFulfilled()
                .subtract(allocation.getAllocatedWeight());
        if (newFulfilled.compareTo(BigDecimal.ZERO) < 0) newFulfilled = BigDecimal.ZERO;
        order.setTotalWeightFulfilled(newFulfilled);

        // Recalculate order status
        if (newFulfilled.compareTo(BigDecimal.ZERO) == 0) {
            order.setOrderStatus(OrderStatus.PENDING);
        } else if (newFulfilled.compareTo(order.getTotalWeight()) >= 0) {
            order.setOrderStatus(OrderStatus.FULLY_ASSIGNED);
        } else {
            order.setOrderStatus(OrderStatus.PARTIALLY_ASSIGNED);
        }
        orderRepository.save(order);

        // Cancel and soft-delete vehicle allocation
        allocation.setUnassignedBy(getCurrentUser());
        allocation.setUnassignedAt(java.time.LocalDateTime.now());
        allocation.setAllocationStatus(VehicleAllocationStatus.CANCELLED);
        allocation.setIsActive(false);
        vehicleAllocationRepository.save(allocation);

        // Restore vehicle status → AVAILABLE
        setVehicleStatus(allocation.getVehicle(), VehicleStatusType.AVAILABLE);
    }

    @Override
    @Transactional
    public StaffAllocationResponse assignStaff(Long orderId, AssignStaffRequest request) {
        Long tenantId = getCurrentTenantId();

        Order order = orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(orderId, tenantId)
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        OrderVehicleAllocation vehicleAllocation = vehicleAllocationRepository
                .findByIdAndTenantIdAndIsActiveTrue(request.getVehicleAllocationId(), tenantId)
                .orElseThrow(() -> new FerosException("Vehicle allocation not found", HttpStatus.NOT_FOUND));

        if (staffAllocationRepository.existsByVehicleAllocationIdAndUserIdAndIsActiveTrue(
                request.getVehicleAllocationId(), request.getUserId())) {
            throw new FerosException("Staff already assigned to this vehicle allocation",
                    HttpStatus.CONFLICT);
        }

        // Within-order conflict: same staff on a different vehicle in this order
        List<StaffAllocationStatus> activeStatuses = List.of(
                StaffAllocationStatus.ALLOCATED, StaffAllocationStatus.IN_TRANSIT);

        if (staffAllocationRepository.existsWithinOrderConflict(
                request.getUserId(), orderId, request.getVehicleAllocationId(), activeStatuses)) {
            throw new FerosException(
                    "Staff is already assigned to another vehicle in this order",
                    HttpStatus.CONFLICT);
        }

        if (request.getExpectedStartDate() != null && request.getExpectedEndDate() != null
                && staffAllocationRepository.existsStaffConflict(
                        request.getUserId(), request.getExpectedStartDate(),
                        request.getExpectedEndDate(), activeStatuses)) {
            throw new FerosException(
                    "Staff is already assigned to another order during this date range",
                    HttpStatus.CONFLICT);
        }

        User user = userRepository.findById(request.getUserId())
                .orElseThrow(() -> new FerosException("User not found", HttpStatus.NOT_FOUND));

        // Get user's role
        Role role = user.getRoles().stream().findFirst()
                .orElseThrow(() -> new FerosException("User has no role", HttpStatus.BAD_REQUEST));

        // Validate role matches the slot (DRIVER slot → must be DRIVER, CLEANER slot → must be CLEANER)
        if (request.getSlotRole() != null) {
            String userRoleName = role.getName().name();
            if (!userRoleName.equals(request.getSlotRole())) {
                String expected = request.getSlotRole().equals("DRIVER") ? "a Driver" : "a Cleaner";
                throw new FerosException("Selected user is not " + expected + ". Only " + request.getSlotRole().toLowerCase() + "s can be assigned to this slot.", HttpStatus.BAD_REQUEST);
            }
        }

        // Validate staff has marked attendance today (PENDING or APPROVED)
        List<AttendanceApprovalStatus> validAttendanceStatuses = List.of(
                AttendanceApprovalStatus.PENDING, AttendanceApprovalStatus.APPROVED);
        boolean hasAttendanceToday = attendanceRepository
                .existsByUserIdAndTenantIdAndAttendanceDateAndApprovalStatusInAndIsActiveTrue(
                        request.getUserId(), tenantId, TimeUtil.today(), validAttendanceStatuses);
        if (!hasAttendanceToday) {
            throw new FerosException(
                    "This " + role.getName().name().toLowerCase() + " has not marked attendance today and cannot be assigned.",
                    HttpStatus.BAD_REQUEST);
        }

        // Validate user is not currently on an active trip
        boolean currentlyAssigned = !staffAllocationRepository.findActiveAllocationsForUser(request.getUserId(), activeStatuses).isEmpty();
        if (currentlyAssigned)
            throw new FerosException("This " + role.getName().name().toLowerCase() + " is currently assigned to another order and is not available.", HttpStatus.CONFLICT);

        // One-vehicle rule (cross-system): also block if the staff member is on a lease or mid-session.
        staffAssignmentGuard.assertNotOnLease(request.getUserId(), tenantId, user.getName());
        staffAssignmentGuard.assertNotInProgress(request.getUserId(), tenantId, user.getName());

        // Cancel any existing active allocation of the same role for this vehicle (swap scenario)
        // Also close the displaced user's VehicleStaffAssignment history record
        User actor = getCurrentUser();
        RoleName incomingRole = role.getName();
        staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(request.getVehicleAllocationId())
                .stream()
                .filter(sa -> sa.getRole().getName() == incomingRole
                           && sa.getAllocationStatus() != StaffAllocationStatus.CANCELLED)
                .forEach(sa -> {
                    sa.setAllocationStatus(StaffAllocationStatus.CANCELLED);
                    sa.setActualEndDate(TimeUtil.today());
                    staffAllocationRepository.save(sa);
                    // Close displaced user's open VehicleStaffAssignment
                    vehicleStaffAssignmentRepository
                            .findByUserIdAndTenantIdAndAssignedToIsNullAndIsActiveTrue(
                                    sa.getUser().getId(), tenantId)
                            .ifPresent(vsa -> {
                                vsa.setAssignedTo(TimeUtil.today());
                                vsa.setUnassignedBy(actor);
                                vsa.setUnassignedAt(java.time.LocalDateTime.now());
                                vehicleStaffAssignmentRepository.save(vsa);
                            });
                });

        OrderStaffAllocation staffAllocation = OrderStaffAllocation.builder()
                .tenant(tenantRepository.findByIdAndIsActiveTrue(tenantId).orElseThrow())
                .order(order)
                .vehicleAllocation(vehicleAllocation)
                .user(user)
                .role(role)
                .expectedStartDate(request.getExpectedStartDate())
                .expectedEndDate(request.getExpectedEndDate())
                .remarks(request.getRemarks())
                .allocatedBy(actor)
                .isActive(true)
                .build();

        OrderStaffAllocation saved = staffAllocationRepository.save(staffAllocation);

        // Sync vehicle-level and LR-level staff assignment
        Vehicle vehicle = vehicleAllocation.getVehicle();
        RoleName roleName = role.getName();
        if (roleName == RoleName.DRIVER) {
            // Clear pointer on any other vehicle this driver is still set as currentDriver
            vehicleRepository.findAssignedVehiclesByStaffUserId(user.getId()).stream()
                    .filter(v -> !v.getId().equals(vehicle.getId())
                              && v.getCurrentDriver() != null
                              && v.getCurrentDriver().getId().equals(user.getId()))
                    .forEach(v -> { v.setCurrentDriver(null); vehicleRepository.save(v); });
            vehicle.setCurrentDriver(user);
            vehicleRepository.save(vehicle);
        } else if (roleName == RoleName.CLEANER) {
            // Clear pointer on any other vehicle this cleaner is still set as currentCleaner
            vehicleRepository.findAssignedVehiclesByStaffUserId(user.getId()).stream()
                    .filter(v -> !v.getId().equals(vehicle.getId())
                              && v.getCurrentCleaner() != null
                              && v.getCurrentCleaner().getId().equals(user.getId()))
                    .forEach(v -> { v.setCurrentCleaner(null); vehicleRepository.save(v); });
            vehicle.setCurrentCleaner(user);
            vehicleRepository.save(vehicle);
        }

        lrRepository.findByVehicleAllocationId(request.getVehicleAllocationId()).ifPresent(lr -> {
            if (roleName == RoleName.DRIVER) lr.setDriver(user);
            else if (roleName == RoleName.CLEANER) lr.setCleaner(user);
            lrRepository.save(lr);
        });

        // Record in VehicleStaffAssignment history
        java.util.Optional<VehicleStaffAssignment> existingVsa = vehicleStaffAssignmentRepository
                .findByUserIdAndTenantIdAndAssignedToIsNullAndIsActiveTrue(user.getId(), tenantId);
        boolean alreadyOnThisVehicle = existingVsa
                .map(e -> e.getVehicle().getId().equals(vehicle.getId()))
                .orElse(false);
        if (!alreadyOnThisVehicle) {
            // Close open assignment on a different vehicle (if any)
            existingVsa.ifPresent(e -> {
                e.setAssignedTo(TimeUtil.today());
                e.setUnassignedBy(actor);
                e.setUnassignedAt(java.time.LocalDateTime.now());
                vehicleStaffAssignmentRepository.save(e);
            });
            vehicleStaffAssignmentRepository.save(VehicleStaffAssignment.builder()
                    .tenant(vehicle.getTenant())
                    .vehicle(vehicle)
                    .user(user)
                    .assignedFrom(TimeUtil.today())
                    .assignedBy(actor)
                    .build());
        }

        String vehicleReg = vehicleAllocation.getVehicle().getRegistrationNumber();
        String src = order.getSourceCity().getName();
        String dest = order.getDestinationCity().getName();
        String orderNum = order.getOrderNumber();
        RoleName assignedRole = role.getName();

        if (assignedRole == RoleName.DRIVER) {
            java.util.Optional<com.feros.api.entity.Lr> lrOpt =
                    lrRepository.findByVehicleAllocationId(request.getVehicleAllocationId());
            if (lrOpt.isPresent()) {
                notificationService.sendToUser(saved.getTenant(), user, NotificationType.TRIP_ASSIGNED,
                        "Trip Ready — " + vehicleReg,
                        "Vehicle " + vehicleReg + " | Order " + orderNum + " | LR " + lrOpt.get().getLrNumber()
                                + " from " + src + " to " + dest + " — you can start the trip");
            } else {
                notificationService.sendToUser(saved.getTenant(), user, NotificationType.TRIP_ASSIGNED,
                        "Trip Assigned — " + vehicleReg,
                        "Vehicle " + vehicleReg + " | Order " + orderNum + " from " + src + " to " + dest
                                + " — LR will be created shortly");
            }
        } else if (assignedRole == RoleName.CLEANER) {
            notificationService.sendToUser(saved.getTenant(), user, NotificationType.TRIP_ASSIGNED,
                    "Trip Assigned — " + vehicleReg,
                    "Vehicle " + vehicleReg + " | Order " + orderNum + " from " + src + " to " + dest);
        }

        return mapToStaffAllocationResponse(saved);
    }

    @Override
    @Transactional
    public void unassignStaff(Long orderId, Long staffAllocationId) {
        Long tenantId = getCurrentTenantId();

        orderRepository.findByIdAndTenantIdAndIsActiveTrue(orderId, tenantId)
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        OrderStaffAllocation allocation = staffAllocationRepository
                .findByIdAndTenantIdAndIsActiveTrue(staffAllocationId, tenantId)
                .orElseThrow(() -> new FerosException("Staff allocation not found", HttpStatus.NOT_FOUND));

        if (!allocation.getOrder().getId().equals(orderId)) {
            throw new FerosException("Allocation does not belong to this order", HttpStatus.BAD_REQUEST);
        }

        if (allocation.getAllocationStatus() == StaffAllocationStatus.IN_TRANSIT) {
            throw new FerosException(
                    "Cannot unassign staff — they are currently in transit",
                    HttpStatus.CONFLICT);
        }

        if (allocation.getAllocationStatus() == StaffAllocationStatus.COMPLETED) {
            throw new FerosException(
                    "Cannot unassign staff — allocation is already completed",
                    HttpStatus.BAD_REQUEST);
        }

        allocation.setAllocationStatus(StaffAllocationStatus.CANCELLED);
        allocation.setIsActive(false);
        staffAllocationRepository.save(allocation);

        // Close VehicleStaffAssignment history record only if it's for this same vehicle
        User actor = getCurrentUser();
        Long vehicleId = allocation.getVehicleAllocation().getVehicle().getId();
        vehicleStaffAssignmentRepository
                .findByUserIdAndTenantIdAndAssignedToIsNullAndIsActiveTrue(
                        allocation.getUser().getId(), tenantId)
                .filter(vsa -> vsa.getVehicle().getId().equals(vehicleId))
                .ifPresent(vsa -> {
                    vsa.setAssignedTo(TimeUtil.today());
                    vsa.setUnassignedBy(actor);
                    vsa.setUnassignedAt(java.time.LocalDateTime.now());
                    vehicleStaffAssignmentRepository.save(vsa);
                });

        // Sync vehicle-level assignment
        Vehicle vehicle = allocation.getVehicleAllocation().getVehicle();
        RoleName roleName = allocation.getRole().getName();
        if (roleName == RoleName.DRIVER && allocation.getUser().getId().equals(
                vehicle.getCurrentDriver() != null ? vehicle.getCurrentDriver().getId() : null)) {
            vehicle.setCurrentDriver(null);
            vehicleRepository.save(vehicle);
        } else if (roleName == RoleName.CLEANER && allocation.getUser().getId().equals(
                vehicle.getCurrentCleaner() != null ? vehicle.getCurrentCleaner().getId() : null)) {
            vehicle.setCurrentCleaner(null);
            vehicleRepository.save(vehicle);
        }

        // Clear driver/cleaner from the LR linked to this vehicle allocation (trip not yet started)
        lrRepository.findByVehicleAllocationId(allocation.getVehicleAllocation().getId())
                .filter(lr -> lr.getLrStatus() != LrStatus.IN_TRANSIT
                        && lr.getLrStatus() != LrStatus.DELIVERED
                        && lr.getLrStatus() != LrStatus.CANCELLED)
                .ifPresent(lr -> {
                    if (roleName == RoleName.DRIVER) lr.setDriver(null);
                    else if (roleName == RoleName.CLEANER) lr.setCleaner(null);
                    lrRepository.save(lr);
                });

        String vehicleReg = vehicle.getRegistrationNumber();
        notificationService.sendToUser(allocation.getTenant(), allocation.getUser(), NotificationType.TRIP_UNASSIGNED,
                "Trip Unassigned",
                "You have been removed from vehicle " + vehicleReg + " (Order: " + allocation.getOrder().getOrderNumber() + ")");
    }

    @Override
    @Transactional
    public OrderResponse updatePaymentStatus(Long id, OrderPaymentStatus paymentStatus) {
        Order order = orderRepository
                .findByIdAndTenantIdAndIsActiveTrue(id, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));

        if (order.getOrderStatus() == OrderStatus.CANCELLED) {
            throw new FerosException("Cannot update payment status of a cancelled order", HttpStatus.BAD_REQUEST);
        }

        if (paymentStatus == OrderPaymentStatus.PAID || paymentStatus == OrderPaymentStatus.PARTIALLY_PAID) {
            boolean hasDelivery = order.getOrderStatus() == OrderStatus.PARTIALLY_DELIVERED
                    || order.getOrderStatus() == OrderStatus.DELIVERED
                    || order.getOrderStatus() == OrderStatus.COMPLETED;
            if (!hasDelivery) {
                throw new FerosException(
                        "Payment cannot be marked as " + paymentStatus.name().replace("_", " ") +
                        " — order must be at least partially delivered first",
                        HttpStatus.BAD_REQUEST);
            }
        }

        order.setOrderPaymentStatus(paymentStatus);

        if (paymentStatus == OrderPaymentStatus.PAID) {
            order.setOrderStatus(OrderStatus.COMPLETED);

            // Release any remaining active vehicle and staff allocations
            List<OrderVehicleAllocation> vehicleAllocations =
                    vehicleAllocationRepository.findByOrderIdAndIsActiveTrue(order.getId());
            for (OrderVehicleAllocation va : vehicleAllocations) {
                if (va.getAllocationStatus() != VehicleAllocationStatus.CANCELLED) {
                    va.setAllocationStatus(VehicleAllocationStatus.DELIVERED);
                    if (va.getActualDeliveryDate() == null) {
                        va.setActualDeliveryDate(TimeUtil.today());
                    }
                    List<OrderStaffAllocation> staffAllocations =
                            staffAllocationRepository.findByVehicleAllocationIdAndIsActiveTrue(va.getId());
                    for (OrderStaffAllocation sa : staffAllocations) {
                        if (sa.getAllocationStatus() != StaffAllocationStatus.CANCELLED) {
                            sa.setAllocationStatus(StaffAllocationStatus.COMPLETED);
                            if (sa.getActualEndDate() == null) {
                                sa.setActualEndDate(TimeUtil.today());
                            }
                        }
                    }
                    staffAllocationRepository.saveAll(staffAllocations);
                }
            }
            for (OrderVehicleAllocation va : vehicleAllocations) {
                if (va.getAllocationStatus() != VehicleAllocationStatus.CANCELLED) {
                    setVehicleStatus(va.getVehicle(), VehicleStatusType.AVAILABLE);
                }
            }
            vehicleAllocationRepository.saveAll(vehicleAllocations);
        }

        return mapToOrderResponse(orderRepository.save(order));
    }

    // ===================== ASSIGNMENT HISTORY =====================
    @Override
    @Transactional(readOnly = true)
    public List<VehicleAssignmentHistoryResponse> getVehicleAllocationHistory(Long vehicleId) {
        Long tenantId = getCurrentTenantId();
        return vehicleAllocationRepository
                .findByVehicleIdAndTenantIdOrderByCreatedAtDesc(vehicleId, tenantId)
                .stream()
                .map(this::mapToVehicleAssignmentHistoryResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<VehicleAssignmentHistoryResponse> getAllVehicleAllocationHistory() {
        Long tenantId = getCurrentTenantId();
        return vehicleAllocationRepository
                .findAllByTenantIdOrderByCreatedAtDesc(tenantId)
                .stream()
                .map(this::mapToVehicleAssignmentHistoryResponse)
                .toList();
    }

    private VehicleAssignmentHistoryResponse mapToVehicleAssignmentHistoryResponse(OrderVehicleAllocation a) {
        return VehicleAssignmentHistoryResponse.builder()
                .id(a.getId())
                .orderId(a.getOrder() != null ? a.getOrder().getId() : null)
                .orderNumber(a.getOrder() != null ? a.getOrder().getOrderNumber() : null)
                .vehicleId(a.getVehicle() != null ? a.getVehicle().getId() : null)
                .vehicleRegistrationNumber(a.getVehicle() != null ? a.getVehicle().getRegistrationNumber() : null)
                .allocatedWeight(a.getAllocatedWeight())
                .allocationStatus(a.getAllocationStatus() != null ? a.getAllocationStatus().name() : null)
                .assignedByName(a.getAllocatedBy() != null ? a.getAllocatedBy().getName() : null)
                .assignedAt(a.getCreatedAt())
                .unassignedByName(a.getUnassignedBy() != null ? a.getUnassignedBy().getName() : null)
                .unassignedAt(a.getUnassignedAt())
                .build();
    }

    // ===================== ORDER SETTLEMENT LEDGER (V1 enhancement) =====================
    // Order-level advance / payment / deduction. Additive: independent of the invoice
    // flow, and only ever touches orderPaymentStatus (never orderStatus/allocations).

    private Order getOrderOrThrow(Long orderId) {
        return orderRepository.findByIdAndTenantIdAndIsActiveTrue(orderId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Order not found", HttpStatus.NOT_FOUND));
    }

    /**
     * The billed value of an order, derived from rate × weight (PER_TON),
     * rate × route km (PER_KM), or the trip rate (PER_TRIP). Used for display,
     * the settlement balance, and the payment cap.
     */
    private BigDecimal computeOrderValue(Order o) {
        BigDecimal rate = o.getFreightRate() != null ? o.getFreightRate() : BigDecimal.ZERO;
        FreightRateType type = o.getFreightRateType();
        if (type == FreightRateType.PER_TON) {
            // Short-closed orders bill on what was actually delivered, not the booked quantity.
            BigDecimal w = (o.getShortCloseReason() != null && o.getTotalWeightFulfilled() != null)
                    ? o.getTotalWeightFulfilled()
                    : (o.getTotalWeight() != null ? o.getTotalWeight() : BigDecimal.ZERO);
            return rate.multiply(w);
        }
        if (type == FreightRateType.PER_KM) {
            BigDecimal km = (o.getRoute() != null && o.getRoute().getDistanceInKm() != null)
                    ? o.getRoute().getDistanceInKm() : BigDecimal.ZERO;
            return rate.multiply(km);
        }
        return rate; // PER_TRIP / fallback — single-trip base rate
    }

    @Override
    @Transactional(readOnly = true)
    public OrderSettlementResponse getOrderSettlement(Long orderId) {
        return buildSettlement(getOrderOrThrow(orderId));
    }

    @Override
    @Transactional
    public OrderSettlementResponse addOrderPayment(Long orderId, OrderPaymentRequest request) {
        Order order = getOrderOrThrow(orderId);

        if (order.getOrderStatus() == OrderStatus.CANCELLED) {
            throw new FerosException("Cannot record money on a cancelled order", HttpStatus.BAD_REQUEST);
        }
        if (request.getType() == OrderPaymentType.DEDUCTION) {
            if (request.getDeductionReason() == null) {
                throw new FerosException("Deduction reason is required", HttpStatus.BAD_REQUEST);
            }
        } else if (request.getPaymentMode() == null) {
            throw new FerosException("Payment mode is required", HttpStatus.BAD_REQUEST);
        }

        // Cap: advance + payment + deductions can never exceed the order value.
        BigDecimal orderValue = computeOrderValue(order);
        if (orderValue.compareTo(BigDecimal.ZERO) <= 0) {
            throw new FerosException("Order value is not set — cannot record payments or deductions",
                    HttpStatus.BAD_REQUEST);
        }
        BigDecimal settled = orderPaymentRepository
                .findByOrderIdAndIsActiveTrueOrderByTxnDateAscIdAsc(orderId).stream()
                .map(e -> e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal remaining = orderValue.subtract(settled);
        if (request.getAmount().compareTo(remaining) > 0) {
            throw new FerosException(
                    "Amount exceeds the remaining balance of " + remaining.stripTrailingZeros().toPlainString(),
                    HttpStatus.BAD_REQUEST);
        }

        OrderPayment entry = OrderPayment.builder()
                .tenant(order.getTenant())
                .order(order)
                .type(request.getType())
                .amount(request.getAmount())
                .txnDate(request.getTxnDate())
                .paymentMode(request.getType() == OrderPaymentType.DEDUCTION ? null : request.getPaymentMode())
                .deductionReason(request.getType() == OrderPaymentType.DEDUCTION ? request.getDeductionReason() : null)
                .remarks(request.getRemarks())
                .createdBy(getCurrentUser())
                .isActive(true)
                .build();
        orderPaymentRepository.save(entry);

        recomputePaymentStatus(order);
        return buildSettlement(order);
    }

    @Override
    @Transactional
    public OrderSettlementResponse deleteOrderPayment(Long orderId, Long paymentId) {
        Order order = getOrderOrThrow(orderId);
        OrderPayment entry = orderPaymentRepository
                .findByIdAndTenantIdAndIsActiveTrue(paymentId, getCurrentTenantId())
                .orElseThrow(() -> new FerosException("Payment entry not found", HttpStatus.NOT_FOUND));
        if (!entry.getOrder().getId().equals(order.getId())) {
            throw new FerosException("Payment entry does not belong to this order", HttpStatus.BAD_REQUEST);
        }
        entry.setIsActive(false);
        orderPaymentRepository.save(entry);

        recomputePaymentStatus(order);
        return buildSettlement(order);
    }

    /** Derive orderPaymentStatus from the ledger. Does NOT touch orderStatus or allocations. */
    private void recomputePaymentStatus(Order order) {
        List<OrderPayment> entries = orderPaymentRepository
                .findByOrderIdAndIsActiveTrueOrderByTxnDateAscIdAsc(order.getId());

        BigDecimal advance = sum(entries, OrderPaymentType.ADVANCE);
        BigDecimal paid = sum(entries, OrderPaymentType.PAYMENT);
        BigDecimal deductions = sum(entries, OrderPaymentType.DEDUCTION);
        BigDecimal orderValue = computeOrderValue(order);
        BigDecimal received = advance.add(paid);
        BigDecimal balance = orderValue.subtract(received).subtract(deductions);

        OrderPaymentStatus status;
        if (balance.compareTo(BigDecimal.ZERO) <= 0 && received.compareTo(BigDecimal.ZERO) > 0) {
            status = deductions.compareTo(BigDecimal.ZERO) > 0 ? OrderPaymentStatus.SETTLED : OrderPaymentStatus.PAID;
        } else if (received.compareTo(BigDecimal.ZERO) <= 0) {
            status = OrderPaymentStatus.UNPAID;
        } else if (paid.compareTo(BigDecimal.ZERO) <= 0) {
            status = OrderPaymentStatus.ADVANCE_PAID;
        } else {
            status = OrderPaymentStatus.PARTIALLY_PAID;
        }
        order.setOrderPaymentStatus(status);
        orderRepository.save(order);
    }

    private BigDecimal sum(List<OrderPayment> entries, OrderPaymentType type) {
        return entries.stream()
                .filter(e -> e.getType() == type)
                .map(e -> e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private OrderSettlementResponse buildSettlement(Order order) {
        List<OrderPayment> entries = orderPaymentRepository
                .findByOrderIdAndIsActiveTrueOrderByTxnDateAscIdAsc(order.getId());

        BigDecimal advance = sum(entries, OrderPaymentType.ADVANCE);
        BigDecimal paid = sum(entries, OrderPaymentType.PAYMENT);
        BigDecimal deductions = sum(entries, OrderPaymentType.DEDUCTION);
        BigDecimal orderValue = computeOrderValue(order);
        BigDecimal received = advance.add(paid);

        return OrderSettlementResponse.builder()
                .orderId(order.getId())
                .orderNumber(order.getOrderNumber())
                .orderValue(orderValue)
                .totalAdvance(advance)
                .totalPaid(paid)
                .totalReceived(received)
                .totalDeductions(deductions)
                .balance(orderValue.subtract(received).subtract(deductions))
                .paymentStatus(order.getOrderPaymentStatus())
                .entries(entries.stream().map(this::mapToOrderPaymentResponse).toList())
                .build();
    }

    private OrderPaymentResponse mapToOrderPaymentResponse(OrderPayment e) {
        return OrderPaymentResponse.builder()
                .id(e.getId())
                .type(e.getType())
                .amount(e.getAmount())
                .txnDate(e.getTxnDate())
                .paymentMode(e.getPaymentMode())
                .deductionReason(e.getDeductionReason())
                .remarks(e.getRemarks())
                .createdById(e.getCreatedBy() != null ? e.getCreatedBy().getId() : null)
                .createdByName(e.getCreatedBy() != null ? e.getCreatedBy().getName() : null)
                .createdAt(e.getCreatedAt())
                .build();
    }

    // ===================== MAPPERS =====================
    // Resolves an optional unit by id; null id → null (defaults to Tons at display time).
    private com.feros.api.entity.master.Unit resolveUnitOrNull(Long unitId) {
        if (unitId == null) return null;
        return unitRepository.findById(unitId)
                .orElseThrow(() -> new FerosException("Unit not found", HttpStatus.NOT_FOUND));
    }

    // Resolves an optional party client by id; null id → null (no party set).
    private Client resolveClientOrNull(Long clientId, Long tenantId) {
        if (clientId == null) return null;
        return clientRepository.findByIdAndTenantIdAndIsActiveTrue(clientId, tenantId)
                .orElseThrow(() -> new FerosException("Party client not found", HttpStatus.NOT_FOUND));
    }

    private OrderResponse mapToOrderResponse(Order o) {
        List<VehicleAllocationResponse> vehicleAllocations = vehicleAllocationRepository
                .findByOrderIdAndIsActiveTrue(o.getId())
                .stream().map(this::mapToVehicleAllocationResponse).toList();

        return OrderResponse.builder()
                .id(o.getId())
                .tenantId(o.getTenant().getId())
                .orderNumber(o.getOrderNumber())
                .orderDate(o.getOrderDate())
                .expectedDeliveryDate(o.getExpectedDeliveryDate())
                .clientId(o.getClient().getId())
                .clientName(o.getClient().getClientName())
                .consignorClientId(o.getConsignorClient() != null ? o.getConsignorClient().getId() : null)
                .consignorClientName(o.getConsignorClient() != null ? o.getConsignorClient().getClientName() : null)
                .consigneeClientId(o.getConsigneeClient() != null ? o.getConsigneeClient().getId() : null)
                .consigneeClientName(o.getConsigneeClient() != null ? o.getConsigneeClient().getClientName() : null)
                .billingPartyClientId(o.getEffectiveBillingClient().getId())
                .billingPartyClientName(o.getEffectiveBillingClient().getClientName())
                .materialTypeId(o.getMaterialType().getId())
                .materialTypeName(o.getMaterialType().getName())
                .totalWeight(o.getTotalWeight())
                .totalWeightFulfilled(o.getTotalWeightFulfilled())
                .remainingWeight(o.getTotalWeight().subtract(o.getTotalWeightFulfilled()).setScale(2, java.math.RoundingMode.HALF_UP))
                .unitId(o.getUnit() != null ? o.getUnit().getId() : null)
                .unitName(o.getUnitLabel())
                .sourceAddress(o.getSourceAddress())
                .sourceCityId(o.getSourceCity().getId())
                .sourceCityName(o.getSourceCity().getName())
                .sourceStateId(o.getSourceState().getId())
                .sourceStateName(o.getSourceState().getName())
                .destinationAddress(o.getDestinationAddress())
                .destinationCityId(o.getDestinationCity().getId())
                .destinationCityName(o.getDestinationCity().getName())
                .destinationStateId(o.getDestinationState().getId())
                .destinationStateName(o.getDestinationState().getName())
                .routeId(o.getRoute() != null ? o.getRoute().getId() : null)
                .routeName(o.getRoute() != null ? o.getRoute().getName() : null)
                .freightRateType(o.getFreightRateType())
                .freightRate(o.getFreightRate())
                .billingOn(o.getBillingOn())
                .totalFreightAmount(computeOrderValue(o))
                .orderStatus(o.getOrderStatus())
                .orderPaymentStatus(o.getOrderPaymentStatus())
                .shortCloseReason(o.getShortCloseReason())
                .shortCloseNote(o.getShortCloseNote())
                .specialInstructions(o.getSpecialInstructions())
                .remarks(o.getRemarks())
                .createdById(o.getCreatedBy().getId())
                .createdByName(o.getCreatedBy().getName())
                .vehicleAllocations(vehicleAllocations)
                .allocationSummary(buildAllocationSummary(o.getId()))
                .isPol(o.getIsPol())
                .isMultiMaterial(o.getIsMultiMaterial())
                .items(orderItemService.toResponses(o.getId()))
                .isActive(o.getIsActive())
                .createdAt(o.getCreatedAt())
                .updatedAt(o.getUpdatedAt())
                .build();
    }

    // Breakdown of an order's vehicle allocations by stage. Includes soft-deleted
    // CANCELLED/BREAKDOWN rows (not in the active list) so the cancelled count is honest.
    // ponytail: per-order query + per-delivered-allocation invoiced check — same N+1 shape the
    // list mapper already has; batch into one grouped query only if order lists get slow.
    private AllocationSummaryResponse buildAllocationSummary(Long orderId) {
        int allocated = 0, inTrip = 0, delivered = 0, invoiced = 0, cancelled = 0;
        for (OrderVehicleAllocation a : vehicleAllocationRepository.findByOrderId(orderId)) {
            switch (a.getAllocationStatus()) {
                case ALLOCATED -> allocated++;
                case LR_CREATED, IN_TRANSIT -> inTrip++;
                case DELIVERED -> {
                    if (isAllocationInvoiced(a.getId())) invoiced++;
                    else delivered++;
                }
                case CANCELLED, BREAKDOWN -> cancelled++;
            }
        }
        return AllocationSummaryResponse.builder()
                .allocated(allocated).inTrip(inTrip).delivered(delivered)
                .invoiced(invoiced).cancelled(cancelled)
                .total(allocated + inTrip + delivered + invoiced + cancelled)
                .build();
    }

    // True when any of the allocation's LRs sit on an active invoice.
    private boolean isAllocationInvoiced(Long allocationId) {
        return lrRepository.findAllByVehicleAllocationId(allocationId).stream()
                .anyMatch(lr -> invoiceLrRepository.existsByLrIdAndIsActiveTrue(lr.getId()));
    }

    private VehicleAllocationResponse mapToVehicleAllocationResponse(OrderVehicleAllocation a) {
        List<OrderStaffAllocation> rawStaff = staffAllocationRepository
                .findByVehicleAllocationIdAndIsActiveTrue(a.getId());

        List<OrderStaffAllocation> allStaff = staffAllocationRepository
                .findAllByVehicleAllocationIdOrderByCreatedAtDesc(a.getId());

        List<StaffAllocationResponse> staffAllocations = rawStaff.stream()
                .filter(s -> s.getAllocationStatus() != StaffAllocationStatus.CANCELLED)
                .map(this::mapToStaffAllocationResponse).toList();

        List<StaffAllocationResponse> staffHistory = allStaff.stream()
                .map(this::mapToStaffAllocationResponse).toList();

        User allocatedDriver = rawStaff.stream()
                .filter(s -> s.getAllocationStatus() != StaffAllocationStatus.CANCELLED
                          && s.getRole().getName() == RoleName.DRIVER)
                .map(OrderStaffAllocation::getUser)
                .findFirst().orElse(null);

        User allocatedCleaner = rawStaff.stream()
                .filter(s -> s.getAllocationStatus() != StaffAllocationStatus.CANCELLED
                          && s.getRole().getName() == RoleName.CLEANER)
                .map(OrderStaffAllocation::getUser)
                .findFirst().orElse(null);

        // fallback to LR snapshot when no staff allocation exists (legacy orders)
        if (allocatedDriver == null || allocatedCleaner == null) {
            List<Lr> lrs = lrRepository.findAllByVehicleAllocationId(a.getId());
            Lr lr = lrs.isEmpty() ? null : lrs.get(0);
            if (lr != null) {
                if (allocatedDriver == null) allocatedDriver = lr.getDriver();
                if (allocatedCleaner == null) allocatedCleaner = lr.getCleaner();
            }
        }

        return VehicleAllocationResponse.builder()
                .id(a.getId())
                .vehicleId(a.getVehicle().getId())
                .vehicleRegistrationNumber(a.getVehicle().getRegistrationNumber())
                .vehicleTypeName(a.getVehicle().getVehicleType() != null ?
                        a.getVehicle().getVehicleType().getName() : null)
                .allocatedWeight(a.getAllocatedWeight())
                .expectedLoadDate(a.getExpectedLoadDate())
                .expectedDeliveryDate(a.getExpectedDeliveryDate())
                .actualLoadDate(a.getActualLoadDate())
                .actualDeliveryDate(a.getActualDeliveryDate())
                .allocationStatus(a.getAllocationStatus())
                .remarks(a.getRemarks())
                .allocatedById(a.getAllocatedBy() != null ? a.getAllocatedBy().getId() : null)
                .allocatedByName(a.getAllocatedBy() != null ? a.getAllocatedBy().getName() : null)
                .currentDriverId(allocatedDriver != null ? allocatedDriver.getId() : null)
                .currentDriverName(allocatedDriver != null ? allocatedDriver.getName() : null)
                .currentDriverPhone(allocatedDriver != null ? allocatedDriver.getPhone() : null)
                .currentCleanerId(allocatedCleaner != null ? allocatedCleaner.getId() : null)
                .currentCleanerName(allocatedCleaner != null ? allocatedCleaner.getName() : null)
                .currentCleanerPhone(allocatedCleaner != null ? allocatedCleaner.getPhone() : null)
                .staffAllocations(staffAllocations)
                .staffHistory(staffHistory)
                .createdAt(a.getCreatedAt())
                .updatedAt(a.getUpdatedAt())
                .build();
    }

    private StaffAllocationResponse mapToStaffAllocationResponse(OrderStaffAllocation s) {
        return StaffAllocationResponse.builder()
                .id(s.getId())
                .userId(s.getUser().getId())
                .userName(s.getUser().getName())
                .userPhone(s.getUser().getPhone())
                .roleName(s.getRole().getName().name())
                .expectedStartDate(s.getExpectedStartDate())
                .expectedEndDate(s.getExpectedEndDate())
                .actualStartDate(s.getActualStartDate())
                .actualEndDate(s.getActualEndDate())
                .allocationStatus(s.getAllocationStatus())
                .remarks(s.getRemarks())
                .allocatedById(s.getAllocatedBy() != null ? s.getAllocatedBy().getId() : null)
                .allocatedByName(s.getAllocatedBy() != null ? s.getAllocatedBy().getName() : null)
                .createdAt(s.getCreatedAt())
                .updatedAt(s.getUpdatedAt())
                .build();
    }
}