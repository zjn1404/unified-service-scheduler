package com.servicescheduler.entity;

public enum AppointmentStatus {
    CONFIRMED(true),
    IN_PROGRESS(true),
    COMPLETED(false),
    CANCELLED(false),
    NO_SHOW(false);

    private final boolean reservesResources;

    AppointmentStatus(boolean reservesResources) {
        this.reservesResources = reservesResources;
    }

    public boolean reservesResources() {
        return reservesResources;
    }

    public boolean canTransitionTo(AppointmentStatus target) {
        return switch (this) {
            case CONFIRMED -> target == IN_PROGRESS || target == CANCELLED || target == NO_SHOW;
            case IN_PROGRESS -> target == COMPLETED;
            case COMPLETED, CANCELLED, NO_SHOW -> false;
        };
    }
}
