package com.servicescheduler.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AppointmentStatusTest {

    @Test
    void confirmedTransitions() {
        assertThat(AppointmentStatus.CONFIRMED.canTransitionTo(AppointmentStatus.IN_PROGRESS)).isTrue();
        assertThat(AppointmentStatus.CONFIRMED.canTransitionTo(AppointmentStatus.CANCELLED)).isTrue();
        assertThat(AppointmentStatus.CONFIRMED.canTransitionTo(AppointmentStatus.NO_SHOW)).isTrue();
        assertThat(AppointmentStatus.CONFIRMED.canTransitionTo(AppointmentStatus.COMPLETED)).isFalse();
        assertThat(AppointmentStatus.CONFIRMED.canTransitionTo(AppointmentStatus.CONFIRMED)).isFalse();
    }

    @Test
    void inProgressTransitions() {
        assertThat(AppointmentStatus.IN_PROGRESS.canTransitionTo(AppointmentStatus.COMPLETED)).isTrue();
        assertThat(AppointmentStatus.IN_PROGRESS.canTransitionTo(AppointmentStatus.CANCELLED)).isFalse();
        assertThat(AppointmentStatus.IN_PROGRESS.canTransitionTo(AppointmentStatus.NO_SHOW)).isFalse();
    }

    @Test
    void terminalStatusesDisallowAllTransitions() {
        for (AppointmentStatus terminal : new AppointmentStatus[]{
                AppointmentStatus.COMPLETED, AppointmentStatus.CANCELLED, AppointmentStatus.NO_SHOW}) {
            for (AppointmentStatus target : AppointmentStatus.values()) {
                assertThat(terminal.canTransitionTo(target)).isFalse();
            }
        }
    }
}
