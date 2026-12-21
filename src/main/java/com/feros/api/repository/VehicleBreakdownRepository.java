package com.feros.api.repository;

import com.feros.api.entity.VehicleBreakdown;
import com.feros.api.enums.BreakdownStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface VehicleBreakdownRepository extends JpaRepository<VehicleBreakdown, Long> {

    Optional<VehicleBreakdown> findFirstByVehicleAllocationIdAndIsActiveTrueOrderByCreatedAtDesc(Long vehicleAllocationId);

    boolean existsByVehicleAllocationIdAndIsActiveTrueAndStatusNotIn(
            Long vehicleAllocationId, List<BreakdownStatus> excludedStatuses);

    List<VehicleBreakdown> findByVehicleIdAndIsActiveTrueOrderByCreatedAtDesc(Long vehicleId);

    List<VehicleBreakdown> findByTenantIdAndIsActiveTrueOrderByCreatedAtDesc(Long tenantId);
    List<VehicleBreakdown> findByTenantIdAndStatusInAndIsActiveTrueOrderByBreakdownDateDesc(Long tenantId, List<BreakdownStatus> statuses);

    Optional<VehicleBreakdown> findByIdAndTenantIdAndIsActiveTrue(Long id, Long tenantId);

    List<VehicleBreakdown> findByOrderIdAndIsActiveTrue(Long orderId);

    @Query("SELECT b FROM VehicleBreakdown b WHERE b.tenant.id = :tenantId AND b.isActive = true " +
           "AND FUNCTION('DATE', b.breakdownDate) BETWEEN :from AND :to ORDER BY b.breakdownDate DESC")
    List<VehicleBreakdown> findByTenantIdAndDateRange(@Param("tenantId") Long tenantId,
                                                       @Param("from") LocalDate from,
                                                       @Param("to") LocalDate to);

    // Breakdowns OPEN at any point in the range: started on/before range end,
    // and not resolved before range start (null resolvedAt = still ongoing).
    @Query("SELECT b FROM VehicleBreakdown b WHERE b.tenant.id = :tenantId AND b.isActive = true " +
           "AND FUNCTION('DATE', b.breakdownDate) <= :to " +
           "AND (b.resolvedAt IS NULL OR FUNCTION('DATE', b.resolvedAt) >= :from) " +
           "ORDER BY b.breakdownDate DESC")
    List<VehicleBreakdown> findActiveInRange(@Param("tenantId") Long tenantId,
                                             @Param("from") LocalDate from,
                                             @Param("to") LocalDate to);

    // Historical fleet status: breakdowns that were open on a given day
    // (started on/before end of day, not resolved before start of day).
    @Query("SELECT b FROM VehicleBreakdown b WHERE b.tenant.id = :tenantId AND b.isActive = true " +
           "AND b.breakdownDate <= :endOfDay AND (b.resolvedAt IS NULL OR b.resolvedAt >= :startOfDay)")
    List<VehicleBreakdown> findActiveOn(@Param("tenantId") Long tenantId,
                                        @Param("startOfDay") LocalDateTime startOfDay,
                                        @Param("endOfDay") LocalDateTime endOfDay);
}
