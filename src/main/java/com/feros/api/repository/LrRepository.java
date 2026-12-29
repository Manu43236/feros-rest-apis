package com.feros.api.repository;

import com.feros.api.entity.Lr;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface LrRepository extends JpaRepository<Lr, Long> {
    List<Lr> findByTenantIdAndIsActiveTrue(Long tenantId);

    @Query("SELECT l FROM Lr l " +
           "LEFT JOIN l.order o " +
           "LEFT JOIN o.billingPartyClient bpc " +
           "LEFT JOIN o.client oc " +
           "WHERE l.tenant.id = :tenantId AND l.isActive = true " +
           "AND (:status IS NULL OR l.lrStatus = :status) " +
           // Effective billing client = billing party if set, else placing client. LEFT JOINs keep
           // LRs whose order has no separate billing party from being dropped when :clientId is null.
           "AND (:clientId IS NULL OR COALESCE(bpc.id, oc.id) = :clientId) " +
           "AND (:search IS NULL OR LOWER(l.lrNumber) LIKE LOWER(CONCAT('%',:search,'%')) " +
           "OR LOWER(l.vehicleAllocation.vehicle.registrationNumber) LIKE LOWER(CONCAT('%',:search,'%')))")
    Page<Lr> findAllPaged(@Param("tenantId") Long tenantId,
                          @Param("status") com.feros.api.enums.LrStatus status,
                          @Param("clientId") Long clientId,
                          @Param("search") String search,
                          Pageable pageable);
    Optional<Lr> findByIdAndTenantIdAndIsActiveTrue(Long id, Long tenantId);
    boolean existsByVehicleAllocationId(Long vehicleAllocationId);
    boolean existsByVehicleAllocationIdAndLrStatusNot(Long vehicleAllocationId, com.feros.api.enums.LrStatus status);
    java.util.Optional<Lr> findByVehicleAllocationId(Long vehicleAllocationId);
    List<Lr> findAllByVehicleAllocationId(Long vehicleAllocationId);
    List<Lr> findByOrderIdAndIsActiveTrue(Long orderId);
    List<Lr> findByOrderIdInAndIsActiveTrue(List<Long> orderIds);

    /** [orderId, activeLrCount] for the given orders — for billing-completion checks. */
    @Query("SELECT l.order.id, COUNT(l) FROM Lr l WHERE l.order.id IN :orderIds AND l.isActive = true GROUP BY l.order.id")
    List<Object[]> countActiveByOrderIds(@Param("orderIds") List<Long> orderIds);
    List<Lr> findByTenantIdAndCreatedByIdAndIsActiveTrue(Long tenantId, Long createdById);
    @Query("SELECT l FROM Lr l WHERE l.tenant.id = :tenantId AND l.isActive = true AND l.lrDate BETWEEN :from AND :to ORDER BY l.lrDate DESC")
    List<Lr> findByTenantIdAndDateRange(@Param("tenantId") Long tenantId, @Param("from") LocalDate from, @Param("to") LocalDate to);
    @Query("SELECT l FROM Lr l WHERE l.tenant.id = :tenantId AND l.isActive = true AND l.lrDate BETWEEN :from AND :to AND l.order.client.id = :clientId ORDER BY l.lrDate DESC")
    List<Lr> findByTenantIdAndDateRangeAndClient(@Param("tenantId") Long tenantId, @Param("from") LocalDate from, @Param("to") LocalDate to, @Param("clientId") Long clientId);

    @Query("SELECT l FROM Lr l WHERE l.tenant.id = :tenantId AND l.isActive = true AND l.lrStatus = :status")
    List<Lr> findByTenantIdAndLrStatus(@Param("tenantId") Long tenantId, @Param("status") com.feros.api.enums.LrStatus status);

    @Query("SELECT l FROM Lr l WHERE l.tenant.id = :tenantId AND l.isActive = true AND FUNCTION('DATE', l.loadedAt) = :date")
    List<Lr> findByTenantIdAndLoadedAtDate(@Param("tenantId") Long tenantId, @Param("date") LocalDate date);

    // Historical fleet status: LRs whose trip was in progress on a given day
    // (loaded on/before end of day, not yet delivered before start of day).
    @Query("SELECT l FROM Lr l WHERE l.tenant.id = :tenantId AND l.isActive = true " +
           "AND l.loadedAt IS NOT NULL AND l.loadedAt <= :endOfDay " +
           "AND (l.deliveredAt IS NULL OR l.deliveredAt >= :startOfDay)")
    List<Lr> findOnTripBetween(@Param("tenantId") Long tenantId,
                               @Param("startOfDay") LocalDateTime startOfDay,
                               @Param("endOfDay") LocalDateTime endOfDay);

    @Query("SELECT l FROM Lr l WHERE l.tenant.id = :tenantId AND l.isActive = true AND FUNCTION('DATE', l.deliveredAt) = :date")
    List<Lr> findByTenantIdAndDeliveredAtDate(@Param("tenantId") Long tenantId, @Param("date") LocalDate date);

    @Query("SELECT l FROM Lr l WHERE l.tenant.id = :tenantId AND l.isActive = true AND l.lrStatus = :status AND l.lrDate BETWEEN :from AND :to")
    List<Lr> findByTenantIdAndLrStatusAndDateRange(@Param("tenantId") Long tenantId, @Param("status") com.feros.api.enums.LrStatus status, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT l FROM Lr l WHERE l.tenant.id = :tenantId AND l.isActive = true AND l.isOverloaded = true AND l.lrDate BETWEEN :from AND :to ORDER BY l.lrDate DESC")
    List<Lr> findOverloadedByTenantIdAndDateRange(@Param("tenantId") Long tenantId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("""
            SELECT DISTINCT l FROM Lr l
            WHERE l.tenant.id = :tenantId
            AND l.isActive = true
            AND (
                EXISTS (
                    SELECT sa FROM OrderStaffAllocation sa
                    WHERE sa.vehicleAllocation.id = l.vehicleAllocation.id
                    AND sa.user.id = :userId
                    AND sa.isActive = true
                    AND sa.allocationStatus <> com.feros.api.enums.StaffAllocationStatus.CANCELLED
                )
                OR (
                    l.driver.id = :userId
                    AND NOT EXISTS (
                        SELECT sa2 FROM OrderStaffAllocation sa2
                        WHERE sa2.vehicleAllocation.id = l.vehicleAllocation.id
                        AND sa2.role.name = com.feros.api.enums.RoleName.DRIVER
                        AND sa2.isActive = true
                        AND sa2.allocationStatus <> com.feros.api.enums.StaffAllocationStatus.CANCELLED
                    )
                )
                OR (
                    l.cleaner.id = :userId
                    AND NOT EXISTS (
                        SELECT sa2 FROM OrderStaffAllocation sa2
                        WHERE sa2.vehicleAllocation.id = l.vehicleAllocation.id
                        AND sa2.role.name = com.feros.api.enums.RoleName.CLEANER
                        AND sa2.isActive = true
                        AND sa2.allocationStatus <> com.feros.api.enums.StaffAllocationStatus.CANCELLED
                    )
                )
            )
            ORDER BY l.id DESC
            """)
    List<Lr> findByTenantIdAndDriverUserId(@Param("tenantId") Long tenantId, @Param("userId") Long userId);

    @Query("""
            SELECT DISTINCT l FROM Lr l
            WHERE l.tenant.id = :tenantId
            AND l.isActive = true
            AND (
                EXISTS (
                    SELECT sa FROM OrderStaffAllocation sa
                    WHERE sa.vehicleAllocation.id = l.vehicleAllocation.id
                    AND sa.user.id = :userId
                    AND sa.isActive = true
                    AND sa.allocationStatus <> com.feros.api.enums.StaffAllocationStatus.CANCELLED
                )
                OR (
                    l.driver.id = :userId
                    AND NOT EXISTS (
                        SELECT sa2 FROM OrderStaffAllocation sa2
                        WHERE sa2.vehicleAllocation.id = l.vehicleAllocation.id
                        AND sa2.role.name = com.feros.api.enums.RoleName.DRIVER
                        AND sa2.isActive = true
                        AND sa2.allocationStatus <> com.feros.api.enums.StaffAllocationStatus.CANCELLED
                    )
                )
                OR (
                    l.cleaner.id = :userId
                    AND NOT EXISTS (
                        SELECT sa2 FROM OrderStaffAllocation sa2
                        WHERE sa2.vehicleAllocation.id = l.vehicleAllocation.id
                        AND sa2.role.name = com.feros.api.enums.RoleName.CLEANER
                        AND sa2.isActive = true
                        AND sa2.allocationStatus <> com.feros.api.enums.StaffAllocationStatus.CANCELLED
                    )
                )
            )
            """)
    Page<Lr> findByTenantIdAndDriverUserIdPaged(@Param("tenantId") Long tenantId, @Param("userId") Long userId, Pageable pageable);

    @Query("SELECT l FROM Lr l WHERE l.vehicleAllocation.vehicle.id = :vehicleId AND l.isActive = true AND l.lrStatus NOT IN :excludedStatuses")
    List<Lr> findActiveByVehicleIdExcludingStatuses(@Param("vehicleId") Long vehicleId, @Param("excludedStatuses") List<com.feros.api.enums.LrStatus> excludedStatuses);

    @Query("SELECT l FROM Lr l WHERE l.vehicleAllocation.vehicle.id = :vehicleId AND l.isActive = true ORDER BY l.lrDate DESC")
    Page<Lr> findByVehicleIdPaged(@Param("vehicleId") Long vehicleId, Pageable pageable);

    @Query("SELECT CASE WHEN COUNT(l) > 0 THEN true ELSE false END FROM Lr l " +
           "WHERE l.vehicleAllocation.vehicle.id = :vehicleId AND l.isActive = true " +
           "AND l.lrStatus = com.feros.api.enums.LrStatus.IN_TRANSIT")
    boolean existsInTransitLrForVehicle(@Param("vehicleId") Long vehicleId);

    @Query("SELECT CASE WHEN COUNT(l) > 0 THEN true ELSE false END FROM Lr l " +
           "WHERE l.driver.id = :userId AND l.tenant.id = :tenantId AND l.isActive = true " +
           "AND l.lrStatus = com.feros.api.enums.LrStatus.IN_TRANSIT")
    boolean existsInTransitLrForDriver(@Param("userId") Long userId, @Param("tenantId") Long tenantId);

    @Query("SELECT l FROM Lr l JOIN FETCH l.order o JOIN FETCH o.client " +
           "WHERE l.vehicleAllocation.vehicle.id = :vehicleId AND l.isActive = true " +
           "AND l.lrStatus = com.feros.api.enums.LrStatus.IN_TRANSIT")
    java.util.Optional<Lr> findInTransitLrByVehicleId(@Param("vehicleId") Long vehicleId);
}