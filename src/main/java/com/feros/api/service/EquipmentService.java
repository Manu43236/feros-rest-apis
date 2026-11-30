package com.feros.api.service;

import com.feros.api.dto.request.EquipmentFuelLogRequest;
import com.feros.api.dto.request.EquipmentMeterReadingRequest;
import com.feros.api.dto.request.EquipmentRequest;
import com.feros.api.dto.request.EquipmentServiceRequest;
import com.feros.api.dto.response.DailyLogResponse;
import com.feros.api.dto.response.EquipmentDashboardResponse;
import com.feros.api.dto.response.EquipmentFuelLogResponse;
import com.feros.api.dto.response.EquipmentMeterReadingResponse;
import com.feros.api.dto.response.EquipmentResponse;
import com.feros.api.dto.response.EquipmentServiceResponse;
import com.feros.api.dto.response.MachineAssignmentHistoryResponse;
import com.feros.api.dto.response.MachineInvoiceItemResponse;
import com.feros.api.enums.EquipmentWorkStatus;

import java.time.LocalDate;
import java.util.List;

public interface EquipmentService {
    EquipmentDashboardResponse getDashboard();
    List<EquipmentResponse> getAllEquipment();
    EquipmentResponse getEquipmentById(Long id);
    EquipmentResponse createEquipment(EquipmentRequest request);
    EquipmentResponse updateEquipment(Long id, EquipmentRequest request);
    EquipmentResponse updateWorkStatus(Long id, EquipmentWorkStatus workStatus);

    // Machine detail page
    List<MachineAssignmentHistoryResponse> getMachineAssignmentHistory(Long equipmentId);
    List<DailyLogResponse> getMachineDailyLogs(Long equipmentId, LocalDate from, LocalDate to);
    List<MachineInvoiceItemResponse> getMachineInvoiceItems(Long equipmentId);

    // Fuel logs
    List<EquipmentFuelLogResponse> getFuelLogs(Long equipmentId);
    EquipmentFuelLogResponse addFuelLog(Long equipmentId, EquipmentFuelLogRequest request);
    EquipmentFuelLogResponse updateFuelLog(Long equipmentId, Long logId, EquipmentFuelLogRequest request);
    void deleteFuelLog(Long equipmentId, Long logId);

    // Meter readings
    List<EquipmentMeterReadingResponse> getMeterReadings(Long equipmentId);
    EquipmentMeterReadingResponse addMeterReading(Long equipmentId, EquipmentMeterReadingRequest request);
    EquipmentMeterReadingResponse updateMeterReading(Long equipmentId, Long readingId, EquipmentMeterReadingRequest request);
    void deleteMeterReading(Long equipmentId, Long readingId);

    // Service records
    List<EquipmentServiceResponse> getServices(Long equipmentId);
    EquipmentServiceResponse createService(Long equipmentId, EquipmentServiceRequest request);
    EquipmentServiceResponse updateService(Long equipmentId, Long serviceId, EquipmentServiceRequest request);
    EquipmentServiceResponse startService(Long equipmentId, Long serviceId);
    EquipmentServiceResponse completeService(Long equipmentId, Long serviceId, com.feros.api.dto.request.EquipmentServiceCompleteRequest request);
    void deleteService(Long equipmentId, Long serviceId);

    // Service tasks — technician assignment + add task (parity with vehicles)
    EquipmentServiceResponse assignTaskTechnician(Long equipmentId, Long serviceId, Long taskId, Long mechanicId);
    EquipmentServiceResponse unassignTaskTechnician(Long equipmentId, Long serviceId, Long taskId);
    EquipmentServiceResponse addTaskToService(Long equipmentId, Long serviceId, com.feros.api.dto.request.EquipmentServiceTaskRequest request);
    EquipmentServiceResponse removeTaskFromService(Long equipmentId, Long serviceId, Long taskId);

    // Cost + attachments + vendor items (parity with vehicles)
    EquipmentServiceResponse updateEstimatedCost(Long equipmentId, Long serviceId, java.math.BigDecimal estimatedCost);
    EquipmentServiceResponse uploadEstimateDoc(Long equipmentId, Long serviceId, org.springframework.web.multipart.MultipartFile file) throws java.io.IOException;
    EquipmentServiceResponse uploadBillDoc(Long equipmentId, Long serviceId, org.springframework.web.multipart.MultipartFile file) throws java.io.IOException;
    com.feros.api.dto.response.ServiceAttachmentResponse addAttachment(Long equipmentId, Long serviceId, com.feros.api.enums.ServiceAttachmentType type, String label, org.springframework.web.multipart.MultipartFile file) throws java.io.IOException;
    void deleteAttachment(Long equipmentId, Long serviceId, Long attachmentId);
    com.feros.api.dto.response.ServiceVendorItemResponse addVendorItem(Long equipmentId, Long serviceId, String description, java.math.BigDecimal cost);
    void deleteVendorItem(Long equipmentId, Long serviceId, Long itemId);

    // Documents (KAN-14) — mirrors vehicle documents
    List<com.feros.api.dto.response.EquipmentDocumentResponse> getDocuments(Long equipmentId);
    com.feros.api.dto.response.EquipmentDocumentResponse addDocument(Long equipmentId, com.feros.api.dto.request.EquipmentDocumentRequest request);
    com.feros.api.dto.response.EquipmentDocumentResponse updateDocument(Long equipmentId, Long docId, com.feros.api.dto.request.EquipmentDocumentRequest request);
    com.feros.api.dto.response.EquipmentDocumentResponse verifyDocument(Long equipmentId, Long docId, boolean verified);
    void deleteDocument(Long equipmentId, Long docId);
    List<com.feros.api.dto.response.EquipmentDocumentResponse> getExpiringDocuments(int days);

    // Breakdowns
    List<com.feros.api.dto.response.EquipmentBreakdownResponse> getAllBreakdowns();
    List<com.feros.api.dto.response.EquipmentServiceResponse> getAllServices();
    List<com.feros.api.dto.response.EquipmentBreakdownResponse> getBreakdowns(Long equipmentId);
    com.feros.api.dto.response.EquipmentBreakdownResponse reportBreakdown(Long equipmentId, com.feros.api.dto.request.EquipmentBreakdownRequest request);
    com.feros.api.dto.response.EquipmentBreakdownResponse resolveBreakdown(Long equipmentId, Long breakdownId);
}
