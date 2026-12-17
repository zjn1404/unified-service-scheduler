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
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "dealership_customers")
@Getter
@NoArgsConstructor
public class DealershipCustomer {

    @EmbeddedId
    private DealershipCustomerId id;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Embeddable
    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class DealershipCustomerId implements Serializable {
        @Column(name = "dealership_id", columnDefinition = "BINARY(16)")
        private UUID dealershipId;

        @Column(name = "customer_id", columnDefinition = "BINARY(16)")
        private UUID customerId;
    }
}
