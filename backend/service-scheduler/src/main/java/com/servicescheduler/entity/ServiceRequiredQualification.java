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
@Table(name = "service_required_qualifications")
@Getter
@NoArgsConstructor
public class ServiceRequiredQualification {

    @EmbeddedId
    private ServiceRequiredQualificationId id;

    @Embeddable
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class ServiceRequiredQualificationId implements Serializable {
        @Column(name = "service_type_id", columnDefinition = "BINARY(16)")
        private UUID serviceTypeId;

        @Column(name = "qualification_id")
        private Long qualificationId;
    }
}
