package com.feros.api.service.impl;

import com.feros.api.util.TimeUtil;
import com.feros.api.dto.request.ActivateSubscriptionRequest;
import com.feros.api.dto.request.AddVehicleAddonRequest;
import com.feros.api.dto.request.ConfirmSubscriptionPaymentRequest;
import com.feros.api.dto.request.CorrectSubscriptionRequest;
import com.feros.api.dto.request.CreateProformaInvoiceRequest;
import com.feros.api.dto.request.ExtendSubscriptionRequest;
import com.feros.api.dto.request.SuspendSubscriptionRequest;
import com.feros.api.dto.response.SubscriptionAddonResponse;
import com.feros.api.dto.response.SubscriptionHistoryResponse;
import com.feros.api.dto.response.SubscriptionInvoiceResponse;
import com.feros.api.dto.response.SubscriptionInvoiceSummaryResponse;
import com.feros.api.entity.*;
import com.feros.api.enums.BillingCycle;
import com.feros.api.enums.NotificationType;
import com.feros.api.enums.RoleName;
import com.feros.api.enums.SubscriptionStatus;
import com.feros.api.exception.FerosException;
import com.feros.api.repository.*;
import com.feros.api.service.NotificationService;
import com.feros.api.service.SubscriptionService;
import com.feros.api.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionServiceImpl implements SubscriptionService {

    private static final BigDecimal GST_RATE = new BigDecimal("0.18");

    private final TenantRepository tenantRepository;
    private final SubscriptionHistoryRepository historyRepository;
    private final SubscriptionInvoiceRepository invoiceRepository;
    private final SubscriptionAddonRepository addonRepository;
    private final NotificationService notificationService;
    private final SubscriptionInvoicePdfService subscriptionInvoicePdfService;


    @Override
    @Transactional
    public SubscriptionHistoryResponse activate(Long tenantId, ActivateSubscriptionRequest request) {
        Tenant tenant = getTenant(tenantId);

        int vehicleCount = request.getVehicleCount();
        BigDecimal pricePerVehicle = request.getPricePerVehicle() != null
                ? request.getPricePerVehicle()
                : BigDecimal.ZERO;

        BigDecimal baseAmount          = calculateBaseAmount(request.getAmount(), pricePerVehicle, vehicleCount,
                request.getBillingCycle());
        BigDecimal installationCharges = request.getInstallationCharges() != null
                ? request.getInstallationCharges() : BigDecimal.ZERO;
        BigDecimal taxableAmount = baseAmount.add(installationCharges);
        BigDecimal gstAmount     = taxableAmount.multiply(GST_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalAmount   = taxableAmount.add(gstAmount);

        LocalDate endDate = calculateEndDate(request.getStartDate(), request.getBillingCycle());
        String planName   = request.getPlanName() != null ? request.getPlanName() : "Custom";

        SubscriptionHistory history = SubscriptionHistory.builder()
                .tenant(tenant)
                .planName(planName)
                .status(SubscriptionStatus.ACTIVE)
                .billingCycle(request.getBillingCycle())
                .vehicleCount(vehicleCount)
                .pricePerVehicle(pricePerVehicle)
                .startDate(request.getStartDate())
                .endDate(endDate)
                .amount(baseAmount)
                .installationCharges(installationCharges.compareTo(BigDecimal.ZERO) > 0 ? installationCharges : null)
                .gstAmount(gstAmount)
                .totalAmount(totalAmount)
                .paymentRef(request.getPaymentRef())
                .notes(request.getNotes())
                .createdBy(SecurityUtil.getCurrentUserId())
                .build();
        history = historyRepository.save(history);

        tenant.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        tenant.setSubscriptionStartDate(request.getStartDate());
        tenant.setSubscriptionEndDate(endDate);
        tenantRepository.save(tenant);

        if (taxableAmount.compareTo(BigDecimal.ZERO) > 0) {
            createInvoice(history, tenant, planName, totalAmount, baseAmount, gstAmount,
                    request.getPaymentRef(), vehicleCount, pricePerVehicle, installationCharges);
        }

        notificationService.sendToRoles(tenant, List.of(RoleName.ADMIN), NotificationType.SUBSCRIPTION_ACTIVATED,
                "Subscription Activated",
                "Your " + planName + " plan has been activated until " + endDate + ".");

        return toHistoryResponse(history, tenant);
    }

    // ─── Extend Trial ─────────────────────────────────────────────────────────

    @Override
    @Transactional
    public SubscriptionHistoryResponse extendTrial(Long tenantId, ExtendSubscriptionRequest request) {
        Tenant tenant = getTenant(tenantId);
        if (tenant.getSubscriptionStatus() != SubscriptionStatus.TRIAL) {
            throw new FerosException("Tenant is not on trial", HttpStatus.BAD_REQUEST);
        }
        LocalDate newEnd = request.getNewEndDate();
        if (newEnd == null) throw new FerosException("New end date is required to extend trial", HttpStatus.BAD_REQUEST);

        tenant.setTrialEndDate(newEnd);
        tenantRepository.save(tenant);

        SubscriptionHistory history = SubscriptionHistory.builder()
                .tenant(tenant)
                .planName("Trial")
                .status(SubscriptionStatus.TRIAL)
                .startDate(tenant.getTrialStartDate() != null ? tenant.getTrialStartDate() : TimeUtil.today())
                .endDate(newEnd)
                .notes(request.getNotes())
                .createdBy(SecurityUtil.getCurrentUserId())
                .build();
        history = historyRepository.save(history);

        notificationService.sendToRoles(tenant, List.of(RoleName.ADMIN), NotificationType.SUBSCRIPTION_ACTIVATED,
                "Trial Extended", "Your trial has been extended to " + newEnd + ".");

        return toHistoryResponse(history, tenant);
    }

    // ─── Extend / Renew ───────────────────────────────────────────────────────

    @Override
    @Transactional
    public SubscriptionHistoryResponse extendSubscription(Long tenantId, ExtendSubscriptionRequest request) {
        Tenant tenant = getTenant(tenantId);

        // Find the most recent ACTIVE or EXPIRED history row to renew from
        SubscriptionHistory previous = historyRepository
                .findAllByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .filter(h -> h.getStatus() == SubscriptionStatus.ACTIVE
                          || h.getStatus() == SubscriptionStatus.EXPIRED)
                .findFirst()
                .orElseThrow(() -> new FerosException("No active or expired subscription found to renew", HttpStatus.NOT_FOUND));

        previous.setStatus(SubscriptionStatus.RENEWED);
        historyRepository.save(previous);

        // Vehicle count: new override, else previous base + active add-ons fold into the new base
        int previousBase = previous.getVehicleCount() != null ? previous.getVehicleCount() : 1;
        int foldedBase = previousBase + addonRepository.sumActiveAddonVehicleCount(previous.getId());
        int vehicleCount = request.getVehicleCount() != null ? request.getVehicleCount() : foldedBase;

        // Price per vehicle: new override > previous rate > 0
        BigDecimal pricePerVehicle = request.getPricePerVehicle() != null
                ? request.getPricePerVehicle()
                : (previous.getPricePerVehicle() != null ? previous.getPricePerVehicle() : BigDecimal.ZERO);

        // Plan name: new override > previous
        String planName = request.getPlanName() != null
                ? request.getPlanName()
                : (previous.getPlanName() != null ? previous.getPlanName() : "Custom");

        // Billing cycle from previous
        BillingCycle billingCycle = previous.getBillingCycle();

        // New period starts the day after the previous one ends — no overlap
        LocalDate newStart = previous.getEndDate() != null
                ? previous.getEndDate().plusDays(1) : TimeUtil.today();

        // End date: provided or auto-calculated from the new start
        LocalDate newEnd = request.getNewEndDate() != null
                ? request.getNewEndDate()
                : calculateEndDate(newStart, billingCycle);

        BigDecimal baseAmount  = calculateBaseAmount(request.getAmount(), pricePerVehicle, vehicleCount, billingCycle);
        BigDecimal gstAmount   = baseAmount.multiply(GST_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalAmount = baseAmount.add(gstAmount);

        SubscriptionHistory history = SubscriptionHistory.builder()
                .tenant(tenant)
                .planName(planName)
                .status(SubscriptionStatus.ACTIVE)
                .billingCycle(billingCycle)
                .vehicleCount(vehicleCount)
                .pricePerVehicle(pricePerVehicle)
                .startDate(newStart)
                .endDate(newEnd)
                .amount(baseAmount)
                .gstAmount(gstAmount)
                .totalAmount(totalAmount)
                .paymentRef(request.getPaymentRef())
                .notes(request.getNotes())
                .createdBy(SecurityUtil.getCurrentUserId())
                .build();
        history = historyRepository.save(history);

        tenant.setSubscriptionEndDate(newEnd);
        tenant.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        tenantRepository.save(tenant);

        if (baseAmount.compareTo(BigDecimal.ZERO) > 0) {
            createInvoice(history, tenant, planName, totalAmount, baseAmount, gstAmount,
                    request.getPaymentRef(), vehicleCount, pricePerVehicle, BigDecimal.ZERO);
        }

        notificationService.sendToRoles(tenant, List.of(RoleName.ADMIN), NotificationType.SUBSCRIPTION_ACTIVATED,
                "Subscription Renewed", "Your subscription has been renewed until " + newEnd + ".");

        return toHistoryResponse(history, tenant);
    }

    // ─── Suspend ──────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public SubscriptionHistoryResponse suspend(Long tenantId, SuspendSubscriptionRequest request) {
        Tenant tenant = getTenant(tenantId);
        tenant.setSubscriptionStatus(SubscriptionStatus.SUSPENDED);
        tenantRepository.save(tenant);

        SubscriptionHistory history = SubscriptionHistory.builder()
                .tenant(tenant)
                .status(SubscriptionStatus.SUSPENDED)
                .startDate(TimeUtil.today())
                .endDate(tenant.getSubscriptionEndDate())
                .notes(request.getNotes())
                .createdBy(SecurityUtil.getCurrentUserId())
                .build();
        history = historyRepository.save(history);

        notificationService.sendToRoles(tenant, List.of(RoleName.ADMIN), NotificationType.SUBSCRIPTION_SUSPENDED,
                "Subscription Suspended",
                "Your subscription has been suspended. Reason: " + request.getNotes());

        return toHistoryResponse(history, tenant);
    }

    // ─── Reactivate (SUSPENDED → ACTIVE only) ────────────────────────────────

    @Override
    @Transactional
    public SubscriptionHistoryResponse reactivate(Long tenantId, String notes) {
        Tenant tenant = getTenant(tenantId);
        if (tenant.getSubscriptionStatus() != SubscriptionStatus.SUSPENDED) {
            throw new FerosException("Tenant subscription is not suspended", HttpStatus.BAD_REQUEST);
        }
        tenant.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
        tenantRepository.save(tenant);

        SubscriptionHistory history = SubscriptionHistory.builder()
                .tenant(tenant)
                .status(SubscriptionStatus.ACTIVE)
                .startDate(TimeUtil.today())
                .endDate(tenant.getSubscriptionEndDate())
                .notes(notes)
                .createdBy(SecurityUtil.getCurrentUserId())
                .build();
        history = historyRepository.save(history);

        notificationService.sendToRoles(tenant, List.of(RoleName.ADMIN), NotificationType.SUBSCRIPTION_ACTIVATED,
                "Subscription Reactivated", "Your subscription has been reactivated.");

        return toHistoryResponse(history, tenant);
    }

    // ─── Queries ──────────────────────────────────────────────────────────────

    @Override
    public List<SubscriptionHistoryResponse> getHistory(Long tenantId) {
        Tenant tenant = getTenant(tenantId);
        return historyRepository.findAllByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .map(h -> toHistoryResponseWithInvoice(h, tenant))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public SubscriptionInvoiceResponse generateInvoiceForHistory(Long tenantId, Long historyId) {
        Tenant tenant = getTenant(tenantId);
        SubscriptionHistory history = historyRepository.findById(historyId)
                .filter(h -> h.getTenant().getId().equals(tenantId))
                .orElseThrow(() -> new FerosException("History record not found", HttpStatus.NOT_FOUND));

        if (invoiceRepository.findBySubscriptionHistoryId(historyId).isPresent()) {
            throw new FerosException("Invoice already exists for this subscription record", HttpStatus.CONFLICT);
        }

        BigDecimal subAmount     = history.getAmount() != null ? history.getAmount() : BigDecimal.ZERO;
        BigDecimal instCharges   = history.getInstallationCharges() != null ? history.getInstallationCharges() : BigDecimal.ZERO;
        BigDecimal taxable       = subAmount.add(instCharges);
        BigDecimal gstAmount     = taxable.multiply(GST_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalAmount   = taxable.add(gstAmount);

        createInvoice(history, tenant, history.getPlanName(), totalAmount, subAmount, gstAmount,
                history.getPaymentRef(), history.getVehicleCount(), history.getPricePerVehicle(), instCharges);

        SubscriptionInvoice invoice = invoiceRepository.findBySubscriptionHistoryId(historyId)
                .orElseThrow(() -> new FerosException("Invoice creation failed", HttpStatus.INTERNAL_SERVER_ERROR));
        return toInvoiceResponse(invoice, tenant);
    }

    @Override
    public List<SubscriptionInvoiceResponse> getInvoices(Long tenantId) {
        Tenant tenant = getTenant(tenantId);
        return invoiceRepository.findAllByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .map(i -> toInvoiceResponse(i, tenant))
                .collect(Collectors.toList());
    }

    @Override
    public SubscriptionInvoiceResponse getInvoiceById(Long tenantId, Long invoiceId) {
        Tenant tenant = getTenant(tenantId);
        SubscriptionInvoice invoice = invoiceRepository.findByIdAndTenant_Id(invoiceId, tenantId)
                .orElseThrow(() -> new FerosException("Invoice not found", HttpStatus.NOT_FOUND));
        return toInvoiceResponse(invoice, tenant);
    }

    @Override
    public byte[] generateInvoicePdf(Long tenantId, Long invoiceId) {
        SubscriptionInvoice invoice = invoiceRepository.findByIdAndTenant_Id(invoiceId, tenantId)
                .orElseThrow(() -> new FerosException("Invoice not found", HttpStatus.NOT_FOUND));
        return subscriptionInvoicePdfService.generate(invoice);
    }

    @Override
    public SubscriptionHistoryResponse getCurrentSubscription(Long tenantId) {
        Tenant tenant = getTenant(tenantId);
        return historyRepository.findAllByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .findFirst()
                .map(h -> toHistoryResponse(h, tenant))
                .orElse(null);
    }

    // ─── Correct ──────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public SubscriptionHistoryResponse correctSubscription(Long tenantId, CorrectSubscriptionRequest request) {
        Tenant tenant = getTenant(tenantId);

        SubscriptionHistory current = historyRepository.findAllByTenantIdOrderByCreatedAtDesc(tenantId)
                .stream()
                .findFirst()
                .orElseThrow(() -> new FerosException("No subscription history to correct", HttpStatus.NOT_FOUND));

        int vehicleCount = request.getVehicleCount() != null
                ? request.getVehicleCount()
                : (current.getVehicleCount() != null ? current.getVehicleCount() : 1);

        BigDecimal pricePerVehicle = request.getPricePerVehicle() != null
                ? request.getPricePerVehicle()
                : (current.getPricePerVehicle() != null ? current.getPricePerVehicle() : BigDecimal.ZERO);

        String planName = request.getPlanName() != null
                ? request.getPlanName()
                : (current.getPlanName() != null ? current.getPlanName() : "Custom");

        BillingCycle billingCycle = current.getBillingCycle();
        if (request.getBillingCycle() != null) {
            try { billingCycle = BillingCycle.valueOf(request.getBillingCycle()); } catch (IllegalArgumentException ignored) {}
        }

        LocalDate endDate = request.getEndDate() != null ? request.getEndDate() : current.getEndDate();

        BigDecimal baseAmount;
        if (request.getAmount() != null) {
            baseAmount = request.getAmount();
        } else {
            baseAmount = calculateBaseAmount(null, pricePerVehicle, vehicleCount, billingCycle);
        }
        BigDecimal gstAmount   = baseAmount.multiply(GST_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalAmount = baseAmount.add(gstAmount);

        String paymentRef = request.getPaymentRef() != null ? request.getPaymentRef() : current.getPaymentRef();

        SubscriptionHistory correction = SubscriptionHistory.builder()
                .tenant(tenant)
                .planName(planName)
                .status(SubscriptionStatus.ACTIVE)
                .billingCycle(billingCycle)
                .vehicleCount(vehicleCount)
                .pricePerVehicle(pricePerVehicle)
                .startDate(current.getStartDate())
                .endDate(endDate)
                .amount(baseAmount)
                .gstAmount(gstAmount)
                .totalAmount(totalAmount)
                .paymentRef(paymentRef)
                .notes("[CORRECTION] " + request.getNotes())
                .createdBy(SecurityUtil.getCurrentUserId())
                .build();
        correction = historyRepository.save(correction);

        if (request.getEndDate() != null) {
            tenant.setSubscriptionEndDate(endDate);
            // Extending the date must reactivate an expired tenant (don't touch SUSPENDED).
            if (tenant.getSubscriptionStatus() == SubscriptionStatus.EXPIRED
                    && !endDate.isBefore(TimeUtil.today())) {
                tenant.setSubscriptionStatus(SubscriptionStatus.ACTIVE);
            }
            tenantRepository.save(tenant);
        }

        return toHistoryResponse(correction, tenant);
    }

    // ─── Scheduled Jobs ───────────────────────────────────────────────────────

    @Scheduled(cron = "0 0 1 * * *")
    @Transactional
    public void autoExpireSubscriptions() {
        LocalDate today = TimeUtil.today();

        for (SubscriptionHistory h : historyRepository.findExpiredActive(today)) {
            h.setStatus(SubscriptionStatus.EXPIRED);
            historyRepository.save(h);
            Tenant tenant = h.getTenant();
            tenant.setSubscriptionStatus(SubscriptionStatus.EXPIRED);
            tenantRepository.save(tenant);
            notificationService.sendToRoles(tenant, List.of(RoleName.ADMIN), NotificationType.SUBSCRIPTION_EXPIRY,
                    "Subscription Expired",
                    "Your subscription has expired. Please contact FEROS support to renew.");
            log.info("Auto-expired subscription for tenant {}", tenant.getId());
        }

        for (SubscriptionHistory h : historyRepository.findExpiredTrials(today)) {
            h.setStatus(SubscriptionStatus.EXPIRED);
            historyRepository.save(h);
            Tenant tenant = h.getTenant();
            tenant.setSubscriptionStatus(SubscriptionStatus.EXPIRED);
            tenantRepository.save(tenant);
            notificationService.sendToRoles(tenant, List.of(RoleName.ADMIN), NotificationType.SUBSCRIPTION_EXPIRY,
                    "Trial Expired",
                    "Your 30-day free trial has expired. Contact FEROS to activate a plan and continue using the platform.");
            log.info("Auto-expired trial for tenant {}", tenant.getId());
        }
    }

    @Scheduled(cron = "0 0 9 * * *")
    public void sendExpiryWarnings() {
        LocalDate sevenDays = TimeUtil.today().plusDays(7);
        LocalDate tomorrow  = TimeUtil.today().plusDays(1);

        historyRepository.findActiveExpiringOn(sevenDays).forEach(h ->
                notificationService.sendToRoles(h.getTenant(), List.of(RoleName.ADMIN), NotificationType.TRIAL_ENDING,
                        "Subscription Expiring in 7 Days",
                        "Your subscription expires on " + h.getEndDate() + ". Please renew to avoid interruption."));

        historyRepository.findTrialsExpiringOn(sevenDays).forEach(h ->
                notificationService.sendToRoles(h.getTenant(), List.of(RoleName.ADMIN), NotificationType.TRIAL_ENDING,
                        "Trial Ending in 7 Days",
                        "Your free trial expires on " + h.getEndDate() + ". Contact FEROS to activate a paid plan."));

        historyRepository.findActiveExpiringOn(tomorrow).forEach(h ->
                notificationService.sendToRoles(h.getTenant(), List.of(RoleName.ADMIN), NotificationType.TRIAL_ENDING,
                        "Subscription Expires Tomorrow",
                        "Your subscription expires tomorrow (" + h.getEndDate() + "). Renew now to avoid access loss."));

        historyRepository.findTrialsExpiringOn(tomorrow).forEach(h ->
                notificationService.sendToRoles(h.getTenant(), List.of(RoleName.ADMIN), NotificationType.TRIAL_ENDING,
                        "Trial Expires Tomorrow",
                        "Your free trial expires tomorrow (" + h.getEndDate() + "). Contact FEROS to activate a plan."));
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private Tenant getTenant(Long tenantId) {
        return tenantRepository.findByIdAndIsActiveTrue(tenantId)
                .orElseThrow(() -> new FerosException("Tenant not found", HttpStatus.NOT_FOUND));
    }

    private BigDecimal calculateBaseAmount(BigDecimal override, BigDecimal pricePerVehicle,
                                           int vehicleCount, BillingCycle cycle) {
        if (override != null) return override;
        if (pricePerVehicle == null || pricePerVehicle.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO;
        int months = switch (cycle != null ? cycle : BillingCycle.MONTHLY) {
            case YEARLY       -> 12;
            case SIX_MONTHS   -> 6;
            case THREE_MONTHS -> 3;
            default           -> 1;
        };
        return pricePerVehicle.multiply(BigDecimal.valueOf(vehicleCount))
                .multiply(BigDecimal.valueOf(months))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private LocalDate calculateEndDate(LocalDate from, BillingCycle cycle) {
        if (cycle == null) return from.plusMonths(1).minusDays(1);
        return switch (cycle) {
            case YEARLY       -> from.plusMonths(12).minusDays(1);
            case SIX_MONTHS   -> from.plusMonths(6).minusDays(1);
            case THREE_MONTHS -> from.plusMonths(3).minusDays(1);
            default           -> from.plusMonths(1).minusDays(1);
        };
    }

    /** Pro-rata duration in months: whole months + remaining days / 30 (FEROS billing convention). */
    private BigDecimal proRataMonths(LocalDate from, LocalDate to) {
        long wholeMonths = java.time.temporal.ChronoUnit.MONTHS.between(from, to);
        int remDays = java.time.Period.between(from.plusMonths(wholeMonths), to).getDays();
        return BigDecimal.valueOf(wholeMonths)
                .add(new BigDecimal(remDays).divide(new BigDecimal("30"), 4, RoundingMode.HALF_UP));
    }

    /** The single ACTIVE base subscription for a tenant (most recent). */
    private SubscriptionHistory activeBase(Long tenantId) {
        return historyRepository.findActiveByTenantId(tenantId).stream().findFirst().orElse(null);
    }

    // ─── Mid-cycle vehicle add-ons ──────────────────────────────────────────────

    @Override
    public Integer getEffectiveSlotLimit(Long tenantId) {
        SubscriptionHistory base = activeBase(tenantId);
        if (base == null || base.getVehicleCount() == null) return null; // unlimited
        return base.getVehicleCount() + addonRepository.sumActiveAddonVehicleCount(base.getId());
    }

    @Override
    public SubscriptionAddonResponse previewAddon(Long tenantId, Integer vehicleCount, BigDecimal pricePerVehicle) {
        getTenant(tenantId);
        SubscriptionHistory base = requireActiveBase(tenantId);
        int count = (vehicleCount != null && vehicleCount > 0) ? vehicleCount : 0;
        BigDecimal rate = resolveAddonRate(pricePerVehicle, base);
        return computeAddon(base, count, rate, null);
    }

    @Override
    @Transactional
    public SubscriptionAddonResponse addVehicles(Long tenantId, AddVehicleAddonRequest request) {
        Tenant tenant = getTenant(tenantId);
        SubscriptionHistory base = requireActiveBase(tenantId);

        int count = request.getVehicleCount();
        BigDecimal rate = resolveAddonRate(request.getPricePerVehicle(), base);
        SubscriptionAddonResponse calc = computeAddon(base, count, rate, null);

        // Pay-now invoice (mirrors activate — confirmed, no proforma flow)
        SubscriptionInvoice invoice = buildAddonInvoice(tenant, base, count, rate,
                calc.getAmount(), calc.getGstAmount(), calc.getTotalAmount(), request.getPaymentRef());
        invoiceRepository.save(invoice);

        SubscriptionAddon addon = SubscriptionAddon.builder()
                .tenant(tenant)
                .subscriptionHistory(base)
                .addonVehicleCount(count)
                .pricePerVehicle(rate)
                .effectiveFrom(TimeUtil.today())
                .effectiveTo(base.getEndDate())
                .amount(calc.getAmount())
                .gstAmount(calc.getGstAmount())
                .totalAmount(calc.getTotalAmount())
                .paymentRef(request.getPaymentRef())
                .invoiceId(invoice.getId())
                .status("ACTIVE")
                .notes(request.getNotes())
                .createdBy(SecurityUtil.getCurrentUserId())
                .build();
        addon = addonRepository.save(addon);

        notificationService.sendToRoles(tenant, List.of(RoleName.ADMIN), NotificationType.SUBSCRIPTION_ACTIVATED,
                "Vehicle Slots Added",
                count + " vehicle slot(s) have been added to your plan until " + base.getEndDate() + ".");

        return toAddonResponse(addon, base);
    }

    @Override
    public List<SubscriptionAddonResponse> getAddons(Long tenantId) {
        SubscriptionHistory base = activeBase(tenantId);
        if (base == null) return List.of();
        return addonRepository.findBySubscriptionHistoryId(base.getId()).stream()
                .map(a -> toAddonResponse(a, base))
                .collect(Collectors.toList());
    }

    private SubscriptionHistory requireActiveBase(Long tenantId) {
        SubscriptionHistory base = activeBase(tenantId);
        if (base == null)
            throw new FerosException("No active subscription to add vehicles to", HttpStatus.BAD_REQUEST);
        if (base.getEndDate() == null)
            throw new FerosException("Active subscription has no end date", HttpStatus.BAD_REQUEST);
        if (!base.getEndDate().isAfter(TimeUtil.today()))
            throw new FerosException("Active subscription has already ended", HttpStatus.BAD_REQUEST);
        return base;
    }

    private BigDecimal resolveAddonRate(BigDecimal override, SubscriptionHistory base) {
        if (override != null && override.compareTo(BigDecimal.ZERO) > 0) return override;
        return base.getPricePerVehicle() != null ? base.getPricePerVehicle() : BigDecimal.ZERO;
    }

    /** Pro-rata add-on amounts for the remaining period (today → base endDate). id left null. */
    private SubscriptionAddonResponse computeAddon(SubscriptionHistory base, int count, BigDecimal rate, Long id) {
        LocalDate from = TimeUtil.today();
        LocalDate to   = base.getEndDate();
        BigDecimal months = proRataMonths(from, to);
        BigDecimal amount = rate.multiply(BigDecimal.valueOf(count)).multiply(months)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal gst    = amount.multiply(GST_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal total  = amount.add(gst);
        int baseCount = base.getVehicleCount() != null ? base.getVehicleCount() : 0;
        int existingAddons = addonRepository.sumActiveAddonVehicleCount(base.getId());

        return SubscriptionAddonResponse.builder()
                .id(id)
                .tenantId(base.getTenant().getId())
                .subscriptionHistoryId(base.getId())
                .addonVehicleCount(count)
                .pricePerVehicle(rate)
                .effectiveFrom(from)
                .effectiveTo(to)
                .amount(amount)
                .gstAmount(gst)
                .totalAmount(total)
                .baseVehicleCount(baseCount)
                .effectiveSlotLimit(baseCount + existingAddons + count)
                .build();
    }

    private SubscriptionInvoice buildAddonInvoice(Tenant tenant, SubscriptionHistory base, int count,
                                                  BigDecimal rate, BigDecimal amount, BigDecimal gst,
                                                  BigDecimal total, String paymentRef) {
        String invoiceNumber = "INV_FEROS_ADDON_"
                + TimeUtil.nowIst()
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));
        return SubscriptionInvoice.builder()
                .invoiceNumber(invoiceNumber)
                .subscriptionHistory(base)
                .tenant(tenant)
                .planName((base.getPlanName() != null ? base.getPlanName() : "Custom") + " — Vehicle Add-on")
                .billingCycle(base.getBillingCycle() != null ? base.getBillingCycle().name() : null)
                .vehicleCount(count)
                .pricePerVehicle(rate)
                .periodStart(TimeUtil.today())
                .periodEnd(base.getEndDate())
                .amount(amount)
                .gstAmount(gst)
                .totalAmount(total)
                .paymentRef(paymentRef)
                .invoiceStatus("CONFIRMED")
                .build();
    }

    private SubscriptionAddonResponse toAddonResponse(SubscriptionAddon a, SubscriptionHistory base) {
        int baseCount = base.getVehicleCount() != null ? base.getVehicleCount() : 0;
        return SubscriptionAddonResponse.builder()
                .id(a.getId())
                .tenantId(a.getTenant().getId())
                .subscriptionHistoryId(base.getId())
                .addonVehicleCount(a.getAddonVehicleCount())
                .pricePerVehicle(a.getPricePerVehicle())
                .effectiveFrom(a.getEffectiveFrom())
                .effectiveTo(a.getEffectiveTo())
                .amount(a.getAmount())
                .gstAmount(a.getGstAmount())
                .totalAmount(a.getTotalAmount())
                .paymentRef(a.getPaymentRef())
                .invoiceId(a.getInvoiceId())
                .status(a.getStatus())
                .notes(a.getNotes())
                .createdAt(a.getCreatedAt())
                .baseVehicleCount(baseCount)
                .effectiveSlotLimit(baseCount + addonRepository.sumActiveAddonVehicleCount(base.getId()))
                .build();
    }

    private void createInvoice(SubscriptionHistory history, Tenant tenant, String planName,
                                BigDecimal totalAmount, BigDecimal amount, BigDecimal gstAmount,
                                String paymentRef, Integer vehicleCount, BigDecimal pricePerVehicle,
                                BigDecimal installationCharges) {
        String invoiceNumber = "INV_FEROS_SUB_"
                + TimeUtil.nowIst()
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));

        SubscriptionInvoice invoice = SubscriptionInvoice.builder()
                .invoiceNumber(invoiceNumber)
                .subscriptionHistory(history)
                .tenant(tenant)
                .planName(planName)
                .billingCycle(history.getBillingCycle() != null ? history.getBillingCycle().name() : null)
                .vehicleCount(vehicleCount)
                .pricePerVehicle(pricePerVehicle)
                .periodStart(history.getStartDate())
                .periodEnd(history.getEndDate())
                .amount(amount)
                .installationCharges(installationCharges != null && installationCharges.compareTo(BigDecimal.ZERO) > 0
                        ? installationCharges : null)
                .gstAmount(gstAmount)
                .totalAmount(totalAmount)
                .paymentRef(paymentRef)
                .build();
        invoiceRepository.save(invoice);
    }

    private SubscriptionHistoryResponse toHistoryResponseWithInvoice(SubscriptionHistory h, Tenant tenant) {
        Long invoiceId = invoiceRepository.findBySubscriptionHistoryId(h.getId())
                .map(SubscriptionInvoice::getId).orElse(null);
        SubscriptionHistoryResponse r = toHistoryResponse(h, tenant);
        r.setInvoiceId(invoiceId);
        return r;
    }

    private SubscriptionHistoryResponse toHistoryResponse(SubscriptionHistory h, Tenant tenant) {
        String planName = h.getPlanName() != null ? h.getPlanName() : "-";

        return SubscriptionHistoryResponse.builder()
                .id(h.getId())
                .tenantId(tenant.getId())
                .companyName(tenant.getCompanyName())
                .planName(planName)
                .vehicleCount(h.getVehicleCount())
                .pricePerVehicle(h.getPricePerVehicle())
                .maxLorries(h.getVehicleCount() != null ? h.getVehicleCount() : -1)
                .maxUsers(-1)  // unlimited — no plan-based user limits
                // All features always included
                .hasFuelLogs(true)
                .hasMeterReadings(true)
                .hasVehicleServices(true)
                .hasAttendance(true)
                .hasPayroll(true)
                .hasInventory(true)
                .hasReports(true)
                .hasCreditNotes(true)
                .status(h.getStatus())
                .billingCycle(h.getBillingCycle())
                .startDate(h.getStartDate())
                .endDate(h.getEndDate())
                .amount(h.getAmount())
                .gstAmount(h.getGstAmount())
                .totalAmount(h.getTotalAmount())
                .paymentRef(h.getPaymentRef())
                .notes(h.getNotes())
                .createdAt(h.getCreatedAt())
                .build();
    }

    private SubscriptionInvoiceResponse toInvoiceResponse(SubscriptionInvoice i, Tenant tenant) {
        // Old invoices (pre-proforma feature) have no invoiceStatus — treat as CONFIRMED
        String status = i.getInvoiceStatus() != null ? i.getInvoiceStatus() : "CONFIRMED";
        String gstType = i.getGstType() != null ? i.getGstType() : "INTRA_STATE";

        BigDecimal gst = i.getGstAmount() != null ? i.getGstAmount() : BigDecimal.ZERO;
        BigDecimal cgst = null, sgst = null, igst = null;
        if ("INTER_STATE".equals(gstType)) {
            igst = gst;
        } else {
            cgst = gst.divide(BigDecimal.TWO, 2, RoundingMode.HALF_UP);
            sgst = gst.subtract(cgst);
        }

        return SubscriptionInvoiceResponse.builder()
                .id(i.getId())
                .invoiceNumber(i.getInvoiceNumber())
                .proformaNumber(i.getProformaNumber())
                .invoiceStatus(status)
                .gstType(gstType)
                .paymentDate(i.getPaymentDate())
                .paymentMode(i.getPaymentMode())
                .confirmedAt(i.getConfirmedAt())
                .cgstAmount(cgst)
                .sgstAmount(sgst)
                .igstAmount(igst)
                .tenantId(i.getTenant().getId())
                .companyName(tenant.getCompanyName())
                .planName(i.getPlanName())
                .billingCycle(i.getBillingCycle())
                .vehicleCount(i.getVehicleCount())
                .pricePerVehicle(i.getPricePerVehicle())
                .periodStart(i.getPeriodStart())
                .periodEnd(i.getPeriodEnd())
                .amount(i.getAmount())
                .installationCharges(i.getInstallationCharges())
                .gstAmount(i.getGstAmount())
                .totalAmount(i.getTotalAmount())
                .paymentRef(i.getPaymentRef())
                .createdAt(i.getCreatedAt())
                .tenantAddress(tenant.getAddress())
                .tenantCity(tenant.getCity())
                .tenantState(tenant.getState())
                .tenantPincode(tenant.getPincode())
                .tenantGstin(tenant.getGstin())
                .additionalChargesJson(i.getAdditionalChargesJson())
                .build();
    }

    // ─── Invoice number helpers ───────────────────────────────────────────────

    private String financialYear(LocalDate date) {
        // FY runs April–March; e.g. Jan 2026 → 2025-26 → "2526"
        int year = date.getMonthValue() >= 4 ? date.getYear() : date.getYear() - 1;
        return String.format("%02d%02d", year % 100, (year + 1) % 100);
    }

    private String nextProformaNumber(LocalDate date) {
        String fy = financialYear(date);
        int seq = invoiceRepository.maxProformaSeq(fy) + 1;
        return String.format("MMPRF%s%02d", fy, seq);
    }

    private String nextInvoiceNumber(LocalDate date) {
        String fy = financialYear(date);
        int seq = invoiceRepository.maxInvoiceSeq(fy) + 1;
        return String.format("MMINV%s%02d", fy, seq);
    }

    // ─── Proforma & Payment Confirmation ─────────────────────────────────────

    @Override
    @Transactional
    public SubscriptionInvoiceResponse createProformaInvoice(Long tenantId, CreateProformaInvoiceRequest request) {
        if (!request.getToDate().isAfter(request.getFromDate())) {
            throw new FerosException("To date must be after from date", HttpStatus.BAD_REQUEST);
        }
        Tenant tenant = getTenant(tenantId);

        // Calendar month calculation: whole months + remaining days / 30
        BigDecimal months = proRataMonths(request.getFromDate(), request.getToDate());
        BigDecimal vehicleBase = request.getRatePerVehicle()
                .multiply(new BigDecimal(request.getVehicleCount()))
                .multiply(months)
                .setScale(2, RoundingMode.HALF_UP);

        // Sum additional charges (onboarding, etc.) — all taxable under GST
        BigDecimal extraTotal = BigDecimal.ZERO;
        String additionalChargesJson = null;
        if (request.getAdditionalCharges() != null && !request.getAdditionalCharges().isEmpty()) {
            extraTotal = request.getAdditionalCharges().stream()
                    .map(c -> c.getAmount() != null ? c.getAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            additionalChargesJson = request.getAdditionalCharges().stream()
                    .map(c -> "{\"name\":\"" + c.getName().replace("\"", "'") + "\",\"amount\":" + c.getAmount() + "}")
                    .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        }

        // Proforma is a quote — GST is NOT applied. Total = base amount only.
        // GST is calculated only when payment is confirmed (tax invoice).
        BigDecimal base = vehicleBase.add(extraTotal);

        LocalDate invoiceDate = request.getInvoiceDate() != null
                ? request.getInvoiceDate()
                : TimeUtil.nowIst().toLocalDate();
        String fyYear = financialYear(invoiceDate);
        int seq = invoiceRepository.maxProformaSeq(fyYear) + 1;
        String proformaNumber = String.format("MMPRF%s%02d", fyYear, seq);

        SubscriptionInvoice invoice = SubscriptionInvoice.builder()
                .proformaNumber(proformaNumber)
                .invoiceStatus("PROFORMA")
                .fyYear(fyYear)
                .sequenceNo(seq)
                .gstType(request.getGstType())
                .tenant(tenant)
                .vehicleCount(request.getVehicleCount())
                .pricePerVehicle(request.getRatePerVehicle())
                .periodStart(request.getFromDate())
                .periodEnd(request.getToDate())
                .amount(base)
                .gstAmount(BigDecimal.ZERO)
                .totalAmount(base)
                .paymentDate(invoiceDate) // stores proforma date for PDF/display
                .additionalChargesJson(additionalChargesJson)
                .build();
        invoiceRepository.save(invoice);
        return toInvoiceResponse(invoice, tenant);
    }

    @Override
    @Transactional
    public SubscriptionInvoiceResponse confirmPayment(Long tenantId, Long invoiceId, ConfirmSubscriptionPaymentRequest request) {
        Tenant tenant = getTenant(tenantId);
        SubscriptionInvoice invoice = invoiceRepository.findByIdAndTenant_Id(invoiceId, tenantId)
                .orElseThrow(() -> new FerosException("Invoice not found", HttpStatus.NOT_FOUND));

        if ("CONFIRMED".equals(invoice.getInvoiceStatus())) {
            throw new FerosException("Invoice is already confirmed", HttpStatus.CONFLICT);
        }

        BigDecimal total = request.getReceivedAmount();
        BigDecimal base  = total.divide(new BigDecimal("1.18"), 2, RoundingMode.HALF_UP);
        BigDecimal gst   = total.subtract(base);

        String fyYear = financialYear(request.getPaymentDate());
        int seq = invoiceRepository.maxInvoiceSeq(fyYear) + 1;
        String invoiceNumber = String.format("MMINV%s%02d", fyYear, seq);

        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setFyYear(fyYear);
        invoice.setSequenceNo(seq);
        invoice.setInvoiceStatus("CONFIRMED");
        invoice.setAmount(base);
        invoice.setGstAmount(gst);
        invoice.setTotalAmount(total);
        invoice.setPaymentDate(request.getPaymentDate());
        invoice.setPaymentMode(request.getPaymentMode());
        invoice.setPaymentRef(request.getPaymentRef());
        invoice.setConfirmedAt(TimeUtil.nowIst());
        invoiceRepository.save(invoice);
        return toInvoiceResponse(invoice, tenant);
    }

    @Override
    public SubscriptionInvoiceSummaryResponse getInvoiceSummary(Long tenantId) {
        getTenant(tenantId);
        BigDecimal subscriptionValue = historyRepository.findAllByTenantIdOrderByCreatedAtDesc(tenantId)
                .stream()
                .filter(h -> h.getTotalAmount() != null)
                .findFirst()
                .map(SubscriptionHistory::getTotalAmount)
                .orElse(BigDecimal.ZERO);

        List<SubscriptionInvoice> all = invoiceRepository.findAllByTenantIdOrderByCreatedAtDesc(tenantId);

        BigDecimal totalInvoiced = all.stream()
                .filter(i -> "CONFIRMED".equals(i.getInvoiceStatus())
                             || i.getInvoiceStatus() == null) // legacy invoices
                .map(i -> i.getTotalAmount() != null ? i.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long pendingProformas = all.stream()
                .filter(i -> "PROFORMA".equals(i.getInvoiceStatus()))
                .count();

        return SubscriptionInvoiceSummaryResponse.builder()
                .totalSubscriptionValue(subscriptionValue)
                .totalInvoiced(totalInvoiced)
                .balanceOutstanding(subscriptionValue.subtract(totalInvoiced))
                .pendingProformas(pendingProformas)
                .build();
    }

    @Override
    @Transactional
    public void deleteProformaInvoice(Long tenantId, Long invoiceId) {
        SubscriptionInvoice invoice = invoiceRepository.findByIdAndTenant_Id(invoiceId, tenantId)
                .orElseThrow(() -> new FerosException("Invoice not found", HttpStatus.NOT_FOUND));
        if ("CONFIRMED".equals(invoice.getInvoiceStatus())) {
            throw new FerosException("Confirmed invoices cannot be deleted", HttpStatus.BAD_REQUEST);
        }
        invoiceRepository.delete(invoice);
    }

    @Override
    @Transactional
    public SubscriptionInvoiceResponse sendProformaInvoice(Long tenantId, Long invoiceId) {
        Tenant tenant = getTenant(tenantId);
        SubscriptionInvoice invoice = invoiceRepository.findByIdAndTenant_Id(invoiceId, tenantId)
                .orElseThrow(() -> new FerosException("Invoice not found", HttpStatus.NOT_FOUND));
        if (!"PROFORMA".equals(invoice.getInvoiceStatus())) {
            throw new FerosException("Only draft invoices can be issued", HttpStatus.BAD_REQUEST);
        }

        // Issuing the invoice: calculate GST and assign MMINV number
        BigDecimal base  = invoice.getAmount();
        BigDecimal gst   = base.multiply(GST_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = base.add(gst);

        LocalDate issueDate = invoice.getPaymentDate() != null ? invoice.getPaymentDate() : TimeUtil.nowIst().toLocalDate();
        String fyYear = financialYear(issueDate);
        String invoiceNumber = String.format("MMINV%s%02d", fyYear, invoiceRepository.maxInvoiceSeq(fyYear) + 1);

        invoice.setInvoiceNumber(invoiceNumber);
        invoice.setGstAmount(gst);
        invoice.setTotalAmount(total);
        invoice.setInvoiceStatus("SENT");
        invoiceRepository.save(invoice);
        return toInvoiceResponse(invoice, tenant);
    }

    @Override
    @Transactional
    public SubscriptionInvoiceResponse updateProformaInvoice(Long tenantId, Long invoiceId, CreateProformaInvoiceRequest request) {
        Tenant tenant = getTenant(tenantId);
        SubscriptionInvoice invoice = invoiceRepository.findByIdAndTenant_Id(invoiceId, tenantId)
                .orElseThrow(() -> new FerosException("Invoice not found", HttpStatus.NOT_FOUND));
        if ("CONFIRMED".equals(invoice.getInvoiceStatus())) {
            throw new FerosException("Confirmed invoices cannot be edited", HttpStatus.BAD_REQUEST);
        }
        if (!request.getToDate().isAfter(request.getFromDate())) {
            throw new FerosException("To date must be after from date", HttpStatus.BAD_REQUEST);
        }

        long wholeMonths2 = java.time.temporal.ChronoUnit.MONTHS.between(request.getFromDate(), request.getToDate());
        int remDays2 = java.time.Period.between(request.getFromDate().plusMonths(wholeMonths2), request.getToDate()).getDays();
        BigDecimal months = BigDecimal.valueOf(wholeMonths2)
                .add(new BigDecimal(remDays2).divide(new BigDecimal("30"), 4, RoundingMode.HALF_UP));
        BigDecimal vehicleBase = request.getRatePerVehicle()
                .multiply(new BigDecimal(request.getVehicleCount()))
                .multiply(months)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal extraTotal = BigDecimal.ZERO;
        String additionalChargesJson = null;
        if (request.getAdditionalCharges() != null && !request.getAdditionalCharges().isEmpty()) {
            extraTotal = request.getAdditionalCharges().stream()
                    .map(c -> c.getAmount() != null ? c.getAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            additionalChargesJson = request.getAdditionalCharges().stream()
                    .map(c -> "{\"name\":\"" + c.getName().replace("\"", "'") + "\",\"amount\":" + c.getAmount() + "}")
                    .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        }

        BigDecimal base = vehicleBase.add(extraTotal);
        LocalDate invoiceDate = request.getInvoiceDate() != null
                ? request.getInvoiceDate()
                : invoice.getPaymentDate(); // keep existing date if not changed

        boolean isSent = "SENT".equals(invoice.getInvoiceStatus());
        BigDecimal gst   = isSent ? base.multiply(GST_RATE).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        BigDecimal total = base.add(gst);

        invoice.setPeriodStart(request.getFromDate());
        invoice.setPeriodEnd(request.getToDate());
        invoice.setVehicleCount(request.getVehicleCount());
        invoice.setPricePerVehicle(request.getRatePerVehicle());
        invoice.setGstType(request.getGstType());
        invoice.setAmount(base);
        invoice.setGstAmount(gst);
        invoice.setTotalAmount(total);
        invoice.setPaymentDate(invoiceDate);
        invoice.setAdditionalChargesJson(additionalChargesJson);
        if (request.getProformaNumber() != null && !request.getProformaNumber().isBlank()) {
            invoice.setProformaNumber(request.getProformaNumber().trim());
        }
        invoiceRepository.save(invoice);
        return toInvoiceResponse(invoice, tenant);
    }

    @Override
    public List<SubscriptionInvoiceResponse> getAllInvoices(Long tenantId, Integer year, Integer month) {
        return invoiceRepository.findAllFiltered(tenantId, year, month)
                .stream()
                .map(i -> toInvoiceResponse(i, i.getTenant()))
                .collect(java.util.stream.Collectors.toList());
    }
}
