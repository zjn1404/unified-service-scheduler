package com.servicescheduler.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

@Entity
@Table(name = "technician_qualifications")
@Getter
@NoArgsConstructor
public class TechnicianQualification {

    @EmbeddedId
    private TechnicianQualificationId id;

    @Embeddable
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class TechnicianQualificationId implements Serializable {
        @Column(name = "technician_id", columnDefinition = "BINARY(16)")
        private UUID technicianId;

        @Column(name = "qualification_id")
        private Long qualificationId;
    }
}
