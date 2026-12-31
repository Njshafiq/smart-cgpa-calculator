package com.smartcgpa.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guests must not be able to fill the whole extraction admission queue and
 * starve logged-in students, while guest mode itself keeps working.
 */
class GuestAdmissionFairnessTest {

    @Test
    @DisplayName("Default queue (4 running + 16 waiting): guests capped at 16, 4 slots reserved")
    void defaultQueueReservesSlotsForLoggedIn() {
        assertEquals(16, MarksheetExtractionServiceImpl.guestAdmissionCap(20));
    }

    @Test
    @DisplayName("Reservation is a quarter of the queue, up to 4 slots")
    void reservationScalesWithQueue() {
        assertEquals(6, MarksheetExtractionServiceImpl.guestAdmissionCap(8));
        assertEquals(9, MarksheetExtractionServiceImpl.guestAdmissionCap(12));
        assertEquals(36, MarksheetExtractionServiceImpl.guestAdmissionCap(40));
        assertTrue(MarksheetExtractionServiceImpl.guestAdmissionCap(40) < 40);
    }

    @Test
    @DisplayName("Small queues keep old behaviour so guest mode is never squeezed out")
    void smallQueuesUnchanged() {
        assertEquals(1, MarksheetExtractionServiceImpl.guestAdmissionCap(1));
        assertEquals(3, MarksheetExtractionServiceImpl.guestAdmissionCap(3));
        assertEquals(7, MarksheetExtractionServiceImpl.guestAdmissionCap(7));
    }
}
