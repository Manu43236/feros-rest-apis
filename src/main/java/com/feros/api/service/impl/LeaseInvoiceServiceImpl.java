package com.feros.api.service.impl;

import com.feros.api.dto.request.LeaseInvoiceClientRequest;
import com.feros.api.dto.request.LeaseInvoiceItemRequest;
import com.feros.api.dto.request.LeaseInvoiceRequest;
import com.feros.api.dto.response.LeaseInvoiceAnnexureResponse;
import com.feros.api.dto.response.LeaseInvoiceItemResponse;
import com.feros.api.dto.response.LeaseInvoicePrefillResponse;
import com.feros.api.dto.response.LeaseInvoiceResponse;
import com.feros.api.entity.*;
import com.feros.api.enums.EquipmentInvoiceStatus;
import com.feros.api.enums.RateType;
import com.feros.api.exception.FerosException;
import com.feros.api.repository.ClientRepository;
import com.feros.api.repository.LeaseInvoiceRepository;
import com.feros.api.repository.LeaseVehicleAssignmentRepository;
import com.feros.api.repository.LeaseVehicleSessionRepository;
import com.feros.api.repository.TenantRepository;
import com.feros.api.repository.VehicleLeaseRepository;
import com.feros.api.service.LeaseInvoiceService;
import com.feros.api.service.NumberGeneratorService;
import com.feros.api.util.NumberUtil;
import com.feros.api.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class LeaseInvoiceServiceImpl implements LeaseInvoiceService {

    private final LeaseInvoiceRepository invoiceRepository;
    private final VehicleLeaseRepository leaseRepository;
    private final LeaseVehicleAssignmentRepository assignmentRepository;
    private final LeaseVehicleSessionRepository sessionRepository;
    private final TenantRepository tenantRepository;
    private final ClientRepository clientRepository;
    private final NumberGeneratorService numberGenerator;

    private Long tenantId() { return SecurityUtil.getCurrentTenantId(); }

    private Tenant tenant() {
        return tenantRepository.findByIdAndIsActiveTrue(tenantId())
                .orElseThrow(() -> new FerosException("Tenant not found", HttpStatus.NOT_FOUND));
    }

    private VehicleLease fetchLease(Long leaseId) {
        return leaseRepository.findByIdAndTenantIdAndIsActiveTrue(leaseId, tenantId())
                .orElseThrow(() -> new FerosException("Lease not found", HttpStatus.NOT_FOUND));
    }

    // ── Get All ───────────────────────────────────────────────────────────────

    @Override
    public List<LeaseInvoiceResponse> getAll() {
        return invoiceRepository.findByTenantIdOrderByCreatedAtDesc(tenantId())
                .stream().map(this::toResponse).collect(Collectors.toList());
    }

    // ── Prefill ───────────────────────────────────────────────────────────────

    @Override
    public List<LeaseInvoicePrefillResponse> prefill(Long leaseId, LocalDate from, LocalDate to) {
        VehicleLease lease = fetchLease(leaseId);
        Map<Long, String> invoiced = invoicedAssignmentMap(lease.getClient().getId(), from, to);
        return prefillLinesForLease(lease, from, to, invoiced);
    }

    @Override
    public List<LeaseInvoicePrefillResponse> prefillByClient(Long clientId, LocalDate from, LocalDate to) {
        Map<Long, String> invoiced = invoicedAssignmentMap(clientId, from, to);
        return leaseRepository.findByClient_IdAndTenantIdAndIsActiveTrue(clientId, tenantId())
                .stream()
                .flatMap(lease -> prefillLinesForLease(lease, from, to, invoiced).stream())
                .collect(Collectors.toList());
    }

    // assignmentId -> invoiceNumber for lease-vehicles already billed (non-cancelled) in the period.
    private Map<Long, String> invoicedAssignmentMap(Long clientId, LocalDate from, LocalDate to) {
        Map<Long, String> map = new HashMap<>();
        for (Object[] row : invoiceRepository.findInvoicedAssignments(clientId, tenantId(), from, to)) {
            map.putIfAbsent((Long) row[0], (String) row[1]);
        }
        return map;
    }

    // Shared: build prefill lines for one lease's overlapping vehicle assignments.
    private List<LeaseInvoicePrefillResponse> prefillLinesForLease(
            VehicleLease lease, LocalDate from, LocalDate to, Map<Long, String> invoiced) {
        return assignmentRepository.findByLeaseIdOrderByStartDateAsc(lease.getId()).stream()
                .filter(a -> !a.getStartDate().isAfter(to)
                        && (a.getEndDate() == null || !a.getEndDate().isBefore(from)))
                .map(a -> {
                    LocalDate start = a.getStartDate().isBefore(from) ? from : a.getStartDate();
                    LocalDate end = (a.getEndDate() == null || a.getEndDate().isAfter(to)) ? to : a.getEndDate();
                    long days = Math.max(1, ChronoUnit.DAYS.between(start, end) + 1);
                    BigDecimal amount = calculateAmount(lease.getRateType(), days, a.getRatePerVehicle());
                    String vehicleType = a.getVehicle().getVehicleType() != null
                            ? a.getVehicle().getVehicleType().getName() : null;
                    String invoicedNumber = invoiced.get(a.getId());

                    return LeaseInvoicePrefillResponse.builder()
                            .leaseId(lease.getId())
                            .leaseNumber(lease.getLeaseNumber())
                            .assignmentId(a.getId())
                            .registrationNumber(a.getVehicle().getRegistrationNumber())
                            .vehicleType(vehicleType)
                            .assignmentStart(a.getStartDate())
                            .assignmentEnd(a.getEndDate())
                            .daysInPeriod((int) days)
                            .rate(a.getRatePerVehicle())
                            .suggestedAmount(amount)
                            .rateType(lease.getRateType().name())
                            .alreadyInvoiced(invoicedNumber != null)
                            .invoicedInvoiceNumber(invoicedNumber)
                            .build();
                })
                .collect(Collectors.toList());
    }

    // ── Create ────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public LeaseInvoiceResponse create(Long leaseId, LeaseInvoiceRequest req) {
        validatePeriod(req.getBillingPeriodStart(), req.getBillingPeriodEnd());

        VehicleLease lease = fetchLease(leaseId);
        Tenant t = tenant();

        LeaseInvoice invoice = LeaseInvoice.builder()
                .tenant(t)
                .lease(lease)
                .client(lease.getClient())
                .invoiceNumber(numberGenerator.generateFY(t.getId(), NumberUtil.Type.LSEINV))
                .invoiceDate(req.getInvoiceDate())
                .dueDate(req.getDueDate())
                .billingPeriodStart(req.getBillingPeriodStart())
                .billingPeriodEnd(req.getBillingPeriodEnd())
                .cgstPercentage(nvl(req.getCgstPercentage()))
                .sgstPercentage(nvl(req.getSgstPercentage()))
                .igstPercentage(nvl(req.getIgstPercentage()))
                .roundOff(nvl(req.getRoundOff()))
                .notes(req.getNotes())
                .build();

        addItems(invoice, req.getItems());
        computeTotals(invoice);
        return toResponse(invoiceRepository.save(invoice));
    }

    // ── Create (client-level, spans multiple leases) ────────────────────────────

    @Override
    @Transactional
    public LeaseInvoiceResponse createForClient(LeaseInvoiceClientRequest req) {
        validatePeriod(req.getBillingPeriodStart(), req.getBillingPeriodEnd());

        Client client = clientRepository.findByIdAndTenantIdAndIsActiveTrue(req.getClientId(), tenantId())
                .orElseThrow(() -> new FerosException("Client not found", HttpStatus.NOT_FOUND));

        // Guard: a lease-vehicle already billed (non-cancelled) in this period can't be invoiced again.
        Map<Long, String> invoiced = invoicedAssignmentMap(
                req.getClientId(), req.getBillingPeriodStart(), req.getBillingPeriodEnd());
        for (LeaseInvoiceItemRequest item : req.getItems()) {
            String existing = item.getLeaseVehicleAssignmentId() != null
                    ? invoiced.get(item.getLeaseVehicleAssignmentId()) : null;
            if (existing != null) {
                throw new FerosException(
                        (item.getRegistrationNumber() != null ? item.getRegistrationNumber() + " is" : "A vehicle is")
                                + " already invoiced for this period on " + existing,
                        HttpStatus.BAD_REQUEST);
            }
        }

        Tenant t = tenant();

        LeaseInvoice invoice = LeaseInvoice.builder()
                .tenant(t)
                .lease(null) // client-level: lines span multiple leases
                .client(client)
                .invoiceNumber(numberGenerator.generateFY(t.getId(), NumberUtil.Type.LSEINV))
                .invoiceDate(req.getInvoiceDate())
                .dueDate(req.getDueDate())
                .billingPeriodStart(req.getBillingPeriodStart())
                .billingPeriodEnd(req.getBillingPeriodEnd())
                .cgstPercentage(nvl(req.getCgstPercentage()))
                .sgstPercentage(nvl(req.getSgstPercentage()))
                .igstPercentage(nvl(req.getIgstPercentage()))
                .roundOff(nvl(req.getRoundOff()))
                .notes(req.getNotes())
                .build();

        addItems(invoice, req.getItems());
        computeTotals(invoice);
        return toResponse(invoiceRepository.save(invoice));
    }

    // ── Full add-style edit (client-level) — DRAFT only, SENT+ locked ────────────

    @Override
    @Transactional
    public LeaseInvoiceResponse update(Long id, LeaseInvoiceClientRequest req) {
        LeaseInvoice invoice = findById(id);
        if (invoice.getStatus() != EquipmentInvoiceStatus.DRAFT) {
            throw new FerosException("Only DRAFT invoices can be edited", HttpStatus.BAD_REQUEST);
        }
        validatePeriod(req.getBillingPeriodStart(), req.getBillingPeriodEnd());

        // Drop current lines first so the "already invoiced" guard doesn't flag this invoice's own vehicles.
        invoice.getItems().clear();
        invoiceRepository.saveAndFlush(invoice);

        Map<Long, String> invoiced = invoicedAssignmentMap(
                invoice.getClient().getId(), req.getBillingPeriodStart(), req.getBillingPeriodEnd());
        for (LeaseInvoiceItemRequest item : req.getItems()) {
            String existing = item.getLeaseVehicleAssignmentId() != null
                    ? invoiced.get(item.getLeaseVehicleAssignmentId()) : null;
            if (existing != null) {
                throw new FerosException(
                        (item.getRegistrationNumber() != null ? item.getRegistrationNumber() + " is" : "A vehicle is")
                                + " already invoiced for this period on " + existing,
                        HttpStatus.BAD_REQUEST);
            }
        }

        invoice.setInvoiceDate(req.getInvoiceDate());
        invoice.setDueDate(req.getDueDate());
        invoice.setBillingPeriodStart(req.getBillingPeriodStart());
        invoice.setBillingPeriodEnd(req.getBillingPeriodEnd());
        invoice.setCgstPercentage(nvl(req.getCgstPercentage()));
        invoice.setSgstPercentage(nvl(req.getSgstPercentage()));
        invoice.setIgstPercentage(nvl(req.getIgstPercentage()));
        invoice.setRoundOff(nvl(req.getRoundOff()));
        invoice.setNotes(req.getNotes());

        addItems(invoice, req.getItems());
        computeTotals(invoice);
        return toResponse(invoiceRepository.save(invoice));
    }

    private void validatePeriod(LocalDate start, LocalDate end) {
        if (end.isAfter(LocalDate.now()))
            throw new FerosException("Billing period end cannot be in the future", HttpStatus.BAD_REQUEST);
        if (end.isBefore(start))
            throw new FerosException("Billing period end must be after start", HttpStatus.BAD_REQUEST);
    }

    private void addItems(LeaseInvoice invoice, List<LeaseInvoiceItemRequest> items) {
        int sortOrder = 0;
        for (LeaseInvoiceItemRequest itemReq : items) {
            BigDecimal amount = itemReq.getAmount() != null
                    ? itemReq.getAmount().setScale(2, RoundingMode.HALF_UP)
                    : (itemReq.getRate() != null && itemReq.getDays() != null
                            ? itemReq.getRate().multiply(BigDecimal.valueOf(itemReq.getDays())).setScale(2, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO);

            invoice.getItems().add(LeaseInvoiceItem.builder()
                    .invoice(invoice)
                    .leaseVehicleAssignmentId(itemReq.getLeaseVehicleAssignmentId())
                    .registrationNumber(itemReq.getRegistrationNumber())
                    .description(itemReq.getDescription())
                    .days(itemReq.getDays())
                    .rate(itemReq.getRate())
                    .amount(amount)
                    .sortOrder(sortOrder)
                    .build());
            sortOrder++;
        }
    }

    // ── Read ──────────────────────────────────────────────────────────────────

    @Override
    public List<LeaseInvoiceResponse> getByLease(Long leaseId) {
        fetchLease(leaseId);
        return invoiceRepository.findByLease_IdAndTenantIdOrderByCreatedAtDesc(leaseId, tenantId())
                .stream().map(this::toResponse).collect(Collectors.toList());
    }

    @Override
    public LeaseInvoiceResponse getById(Long id) {
        return toResponse(findById(id));
    }

    // ── Annexure (day-wise / vehicle-wise / session-wise) ───────────────────────

    @Override
    @Transactional(readOnly = true)
    public LeaseInvoiceAnnexureResponse getAnnexure(Long id) {
        LeaseInvoice invoice = findById(id);
        LocalDate periodStart = invoice.getBillingPeriodStart();
        LocalDate periodEnd = invoice.getBillingPeriodEnd();

        // Every session for the invoice's lease-vehicle assignments that falls inside the billing period.
        List<LeaseVehicleSession> sessions = new ArrayList<>();
        invoice.getItems().stream()
                .map(LeaseInvoiceItem::getLeaseVehicleAssignmentId)
                .filter(Objects::nonNull)
                .distinct()
                .forEach(assignmentId -> sessionRepository
                        .findByAssignmentIdOrderByStartTimeDesc(assignmentId).stream()
                        .filter(s -> inPeriod(s.getStartTime().toLocalDate(), periodStart, periodEnd))
                        .forEach(sessions::add));

        // Group Lease → Date (start date) → Vehicle (reg no) → sessions, all ordered.
        sessions.sort(Comparator
                .comparing((LeaseVehicleSession s) -> s.getAssignment().getLease().getLeaseNumber(),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(s -> s.getStartTime().toLocalDate())
                .thenComparing(s -> s.getAssignment().getVehicle().getRegistrationNumber(),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LeaseVehicleSession::getStartTime));

        Map<Long, LeaseInvoiceAnnexureResponse.LeaseGroup> leaseGroups = new LinkedHashMap<>();
        Map<Long, Map<LocalDate, LeaseInvoiceAnnexureResponse.DayGroup>> dayGroups = new HashMap<>();
        Map<String, LeaseInvoiceAnnexureResponse.VehicleGroup> vehicleGroups = new HashMap<>();

        for (LeaseVehicleSession s : sessions) {
            LeaseVehicleAssignment a = s.getAssignment();
            VehicleLease lease = a.getLease();
            LocalDate date = s.getStartTime().toLocalDate();
            String reg = a.getVehicle().getRegistrationNumber();

            LeaseInvoiceAnnexureResponse.LeaseGroup leaseGroup = leaseGroups.computeIfAbsent(
                    lease.getId(), k -> LeaseInvoiceAnnexureResponse.LeaseGroup.builder()
                            .leaseId(lease.getId())
                            .leaseNumber(lease.getLeaseNumber())
                            .days(new ArrayList<>())
                            .build());

            LeaseInvoiceAnnexureResponse.DayGroup dayGroup = dayGroups
                    .computeIfAbsent(lease.getId(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(date, k -> {
                        LeaseInvoiceAnnexureResponse.DayGroup g = LeaseInvoiceAnnexureResponse.DayGroup.builder()
                                .date(date).vehicles(new ArrayList<>()).build();
                        leaseGroup.getDays().add(g);
                        return g;
                    });

            LeaseInvoiceAnnexureResponse.VehicleGroup vehicleGroup = vehicleGroups
                    .computeIfAbsent(lease.getId() + "|" + date + "|" + reg, k -> {
                        LeaseInvoiceAnnexureResponse.VehicleGroup g = LeaseInvoiceAnnexureResponse.VehicleGroup.builder()
                                .registrationNumber(reg).sessions(new ArrayList<>()).build();
                        dayGroup.getVehicles().add(g);
                        return g;
                    });

            vehicleGroup.getSessions().add(LeaseInvoiceAnnexureResponse.SessionRow.builder()
                    .divisionName(s.getDivisionName())
                    .driverName(s.getDriverName())
                    .startTime(s.getStartTime())
                    .endTime(s.getEndTime())
                    .kmDriven(s.getKmDriven())
                    .hoursWorked(s.getHoursWorked())
                    .build());
        }

        return LeaseInvoiceAnnexureResponse.builder()
                .leases(new ArrayList<>(leaseGroups.values()))
                .build();
    }

    private boolean inPeriod(LocalDate date, LocalDate start, LocalDate end) {
        if (start != null && date.isBefore(start)) return false;
        return end == null || !date.isAfter(end);
    }

    // ── Update status ─────────────────────────────────────────────────────────

    @Override
    @Transactional
    public LeaseInvoiceResponse updateStatus(Long id, EquipmentInvoiceStatus newStatus) {
        LeaseInvoice invoice = findById(id);
        invoice.setStatus(newStatus);
        return toResponse(invoiceRepository.save(invoice));
    }

    // ── Delete ────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public void delete(Long id) {
        LeaseInvoice invoice = findById(id);
        if (invoice.getStatus() != EquipmentInvoiceStatus.DRAFT)
            throw new FerosException("Only DRAFT invoices can be deleted", HttpStatus.BAD_REQUEST);
        invoiceRepository.delete(invoice);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private LeaseInvoice findById(Long id) {
        return invoiceRepository.findByIdAndTenantId(id, tenantId())
                .orElseThrow(() -> new FerosException("Invoice not found", HttpStatus.NOT_FOUND));
    }

    private void computeTotals(LeaseInvoice invoice) {
        BigDecimal subtotal = invoice.getItems().stream()
                .map(LeaseInvoiceItem::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);

        BigDecimal cgstAmt = subtotal.multiply(invoice.getCgstPercentage())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal sgstAmt = subtotal.multiply(invoice.getSgstPercentage())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal igstAmt = subtotal.multiply(invoice.getIgstPercentage())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal taxAmt = cgstAmt.add(sgstAmt).add(igstAmt);

        invoice.setSubtotal(subtotal);
        invoice.setCgstAmount(cgstAmt);
        invoice.setSgstAmount(sgstAmt);
        invoice.setIgstAmount(igstAmt);
        invoice.setTaxAmount(taxAmt);
        invoice.setTotalAmount(subtotal.add(taxAmt).add(nvl(invoice.getRoundOff())));
    }

    private BigDecimal calculateAmount(RateType rateType, long days, BigDecimal rate) {
        if (rateType == RateType.MONTHLY) {
            return rate.multiply(BigDecimal.valueOf(days))
                    .divide(BigDecimal.valueOf(30), 2, RoundingMode.HALF_UP);
        }
        return rate.multiply(BigDecimal.valueOf(days)).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal nvl(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    private LeaseInvoiceResponse toResponse(LeaseInvoice inv) {
        Client client = inv.getClient();
        Tenant tenant = inv.getTenant();
        VehicleLease lease = inv.getLease();

        List<LeaseInvoiceItemResponse> items = inv.getItems().stream()
                .map(i -> LeaseInvoiceItemResponse.builder()
                        .id(i.getId())
                        .leaseVehicleAssignmentId(i.getLeaseVehicleAssignmentId())
                        .registrationNumber(i.getRegistrationNumber())
                        .description(i.getDescription())
                        .days(i.getDays())
                        .rate(i.getRate())
                        .amount(i.getAmount())
                        .sortOrder(i.getSortOrder())
                        .build())
                .collect(Collectors.toList());

        return LeaseInvoiceResponse.builder()
                .id(inv.getId())
                .invoiceNumber(inv.getInvoiceNumber())
                .leaseId(lease != null ? lease.getId() : null)
                .leaseNumber(lease != null ? lease.getLeaseNumber() : null)
                .clientId(client.getId())
                .clientName(client.getClientName())
                .invoiceDate(inv.getInvoiceDate())
                .dueDate(inv.getDueDate())
                .billingPeriodStart(inv.getBillingPeriodStart())
                .billingPeriodEnd(inv.getBillingPeriodEnd())
                .status(inv.getStatus())
                .subtotal(inv.getSubtotal())
                .cgstPercentage(inv.getCgstPercentage())
                .sgstPercentage(inv.getSgstPercentage())
                .igstPercentage(inv.getIgstPercentage())
                .cgstAmount(inv.getCgstAmount())
                .sgstAmount(inv.getSgstAmount())
                .igstAmount(inv.getIgstAmount())
                .taxAmount(inv.getTaxAmount())
                .roundOff(inv.getRoundOff())
                .totalAmount(inv.getTotalAmount())
                .notes(inv.getNotes())
                .items(items)
                .tenantName(tenant.getCompanyName())
                .tenantGstin(tenant.getGstin())
                .tenantAddress(tenant.getAddress())
                .tenantState(tenant.getState())
                .clientGstin(client.getGstin())
                .clientAddress(client.getAddress())
                .clientStateName(client.getState() != null ? client.getState().getName() : null)
                .createdAt(inv.getCreatedAt())
                .updatedAt(inv.getUpdatedAt())
                .build();
    }
}
