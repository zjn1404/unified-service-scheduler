CREATE TABLE IF NOT EXISTS dealerships (
    id BINARY(16) NOT NULL,
    name VARCHAR(150) NOT NULL,
    timezone VARCHAR(64) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS business_hours (
    dealership_id BINARY(16) NOT NULL,
    day_of_week TINYINT NOT NULL,
    open_time TIME NULL DEFAULT '08:00:00',
    close_time TIME NULL DEFAULT '20:00:00',
    closed BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (dealership_id, day_of_week),
    CONSTRAINT fk_business_hours_dealership
        FOREIGN KEY (dealership_id) REFERENCES dealerships (id),
    CONSTRAINT chk_business_hours_dow
        CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT chk_business_hours_window
        CHECK (closed = TRUE OR (open_time IS NOT NULL AND close_time IS NOT NULL AND open_time < close_time))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS customers (
    id BINARY(16) NOT NULL,
    name VARCHAR(150) NOT NULL,
    email VARCHAR(255) NOT NULL,
    phone VARCHAR(40) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customers_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS dealership_customers (
    dealership_id BINARY(16) NOT NULL,
    customer_id BINARY(16) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (dealership_id, customer_id),
    KEY idx_dc_customer (customer_id),
    CONSTRAINT fk_dc_dealership
        FOREIGN KEY (dealership_id) REFERENCES dealerships (id),
    CONSTRAINT fk_dc_customer
        FOREIGN KEY (customer_id) REFERENCES customers (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS vehicles (
    id BINARY(16) NOT NULL,
    customer_id BINARY(16) NOT NULL,
    registration_number VARCHAR(32) NOT NULL,
    vin VARCHAR(32) NULL,
    make VARCHAR(80) NOT NULL,
    model VARCHAR(80) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_vehicles_reg (registration_number),
    UNIQUE KEY uk_vehicle_id_customer (id, customer_id),
    CONSTRAINT fk_vehicles_customer
        FOREIGN KEY (customer_id) REFERENCES customers (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS service_types (
    id BINARY(16) NOT NULL,
    dealership_id BINARY(16) NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500) NULL,
    duration_minutes INT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_service_type_id_dealership (id, dealership_id),
    UNIQUE KEY uk_service_type_dealership_name (dealership_id, name),
    CONSTRAINT fk_service_types_dealership
        FOREIGN KEY (dealership_id) REFERENCES dealerships (id),
    CONSTRAINT chk_service_type_duration
        CHECK (duration_minutes > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS technicians (
    id BINARY(16) NOT NULL,
    dealership_id BINARY(16) NOT NULL,
    name VARCHAR(150) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_technician_id_dealership (id, dealership_id),
    CONSTRAINT fk_technicians_dealership
        FOREIGN KEY (dealership_id) REFERENCES dealerships (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS service_bays (
    id BINARY(16) NOT NULL,
    dealership_id BINARY(16) NOT NULL,
    name VARCHAR(100) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_bay_id_dealership (id, dealership_id),
    UNIQUE KEY uk_bay_dealership_name (dealership_id, name),
    CONSTRAINT fk_service_bays_dealership
        FOREIGN KEY (dealership_id) REFERENCES dealerships (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS qualifications (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(255) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_qualifications_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS technician_qualifications (
    technician_id BINARY(16) NOT NULL,
    qualification_id BIGINT NOT NULL,
    PRIMARY KEY (technician_id, qualification_id),
    CONSTRAINT fk_tq_technician
        FOREIGN KEY (technician_id) REFERENCES technicians (id),
    CONSTRAINT fk_tq_qualification
        FOREIGN KEY (qualification_id) REFERENCES qualifications (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS service_required_qualifications (
    service_type_id BINARY(16) NOT NULL,
    qualification_id BIGINT NOT NULL,
    PRIMARY KEY (service_type_id, qualification_id),
    CONSTRAINT fk_srq_service_type
        FOREIGN KEY (service_type_id) REFERENCES service_types (id),
    CONSTRAINT fk_srq_qualification
        FOREIGN KEY (qualification_id) REFERENCES qualifications (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS appointments (
    id BINARY(16) NOT NULL,
    dealership_id BINARY(16) NOT NULL,
    customer_id BINARY(16) NOT NULL,
    vehicle_id BINARY(16) NOT NULL,
    service_type_id BINARY(16) NOT NULL,
    technician_id BINARY(16) NOT NULL,
    service_bay_id BINARY(16) NOT NULL,
    service_name_snapshot VARCHAR(120) NOT NULL,
    service_description_snapshot VARCHAR(500) NULL,
    service_duration_minutes_snapshot INT NOT NULL,
    start_time DATETIME(6) NOT NULL,
    end_time DATETIME(6) NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    created_by BINARY(16) NULL,
    updated_by BINARY(16) NULL,
    PRIMARY KEY (id),
    KEY idx_appointment_technician_time (technician_id, status, start_time, end_time),
    KEY idx_appointment_bay_time (service_bay_id, status, start_time, end_time),
    KEY idx_appointment_vehicle_time (vehicle_id, status, start_time, end_time),
    KEY idx_appointment_dealership_time (dealership_id, start_time),
    KEY idx_appointment_customer_time (customer_id, start_time),
    CONSTRAINT chk_appointments_interval
        CHECK (start_time < end_time),
    CONSTRAINT chk_appointments_duration_snapshot
        CHECK (service_duration_minutes_snapshot > 0),
    CONSTRAINT fk_appointments_dealership_customer
        FOREIGN KEY (dealership_id, customer_id) REFERENCES dealership_customers (dealership_id, customer_id),
    CONSTRAINT fk_appointments_vehicle_customer
        FOREIGN KEY (vehicle_id, customer_id) REFERENCES vehicles (id, customer_id),
    CONSTRAINT fk_appointments_service_type_dealership
        FOREIGN KEY (service_type_id, dealership_id) REFERENCES service_types (id, dealership_id),
    CONSTRAINT fk_appointments_technician_dealership
        FOREIGN KEY (technician_id, dealership_id) REFERENCES technicians (id, dealership_id),
    CONSTRAINT fk_appointments_bay_dealership
        FOREIGN KEY (service_bay_id, dealership_id) REFERENCES service_bays (id, dealership_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS appointment_audits (
    id BINARY(16) NOT NULL,
    appointment_id BINARY(16) NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    actor_id BINARY(16) NULL,
    actor_type VARCHAR(32) NOT NULL,
    old_values JSON NULL,
    new_values JSON NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_appointment_audit_history (appointment_id, occurred_at, id),
    CONSTRAINT fk_appointment_audits_appointment
        FOREIGN KEY (appointment_id) REFERENCES appointments (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
