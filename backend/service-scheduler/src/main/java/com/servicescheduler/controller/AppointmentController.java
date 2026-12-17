package com.servicescheduler.controller;

import com.servicescheduler.dto.AppointmentDtos.AppointmentAuditResponse;
import com.servicescheduler.dto.AppointmentDtos.AppointmentResponse;
import com.servicescheduler.dto.AppointmentDtos.CancelRequest;
import com.servicescheduler.dto.AppointmentDtos.CreateAppointmentRequest;
import com.servicescheduler.dto.AppointmentDtos.PagedResponse;
import com.servicescheduler.dto.AppointmentDtos.StatusTransitionRequest;
import com.servicescheduler.service.AppointmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/appointments")
@RequiredArgsConstructor
public class AppointmentController {

    private final AppointmentService appointmentService;

    @PostMapping
    public ResponseEntity<AppointmentResponse> createAppointment(
            @Valid @RequestBody CreateAppointmentRequest request,
            @RequestHeader(value = "X-Actor-Id", required = false) UUID actorId,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        AppointmentResponse response = appointmentService.createAppointment(request, actorId, idempotencyKey);
        return ResponseEntity
                .created(URI.create("/api/v1/appointments/" + response.id()))
                .body(response);
    }

    @GetMapping("/{id}")
    public AppointmentResponse getAppointment(@PathVariable UUID id) {
        return appointmentService.getAppointment(id);
    }

    @GetMapping
    public PagedResponse<AppointmentResponse> listAppointments(
            @RequestParam UUID dealershipId,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return appointmentService.listAppointments(dealershipId, customerId, date, from, to, page, size);
    }

    @PatchMapping("/{id}/cancel")
    public AppointmentResponse cancelAppointment(
            @PathVariable UUID id,
            @RequestBody(required = false) CancelRequest request,
            @RequestHeader(value = "X-Actor-Id", required = false) UUID actorId,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        String reason = request != null ? request.reason() : null;
        return appointmentService.cancelAppointment(id, reason, actorId, idempotencyKey);
    }

    @PatchMapping("/{id}/status")
    public AppointmentResponse transitionStatus(
            @PathVariable UUID id,
            @Valid @RequestBody StatusTransitionRequest request,
            @RequestHeader(value = "X-Actor-Id", required = false) UUID actorId,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        return appointmentService.transitionStatus(id, request.status(), request.reason(), actorId, idempotencyKey);
    }

    @GetMapping("/{id}/history")
    public List<AppointmentAuditResponse> getHistory(@PathVariable UUID id) {
        return appointmentService.getHistory(id);
    }
}
