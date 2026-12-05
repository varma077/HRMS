
package com.hrms.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hrms.backend.entity.Attendance;
import com.hrms.backend.entity.Shift;

class AttendanceCalculationServiceTest {

    private AttendanceCalculationService attendanceCalculationService;
    private Shift dayShift;

    @BeforeEach
    void setUp() {
        attendanceCalculationService = new AttendanceCalculationService();

        dayShift = new Shift();
        dayShift.setName("Day Shift");
        dayShift.setStartTime(LocalTime.of(9, 0));
        dayShift.setEndTime(LocalTime.of(17, 0));
        dayShift.setBreakDurationMinutes(60);
    }

    @Test
    void shouldNotMarkEmployeeLateAtGracePeriodBoundary() {
        Attendance attendance = attendance(
                LocalTime.of(9, 15), LocalTime.of(17, 0));

        attendanceCalculationService.calculateAttendanceMetrics(
                attendance, dayShift);

        assertFalse(attendance.getIsLate());
        assertFalse(attendance.getIsEarlyExit());
        assertEquals("PRESENT", attendance.getStatus());
        assertEquals(405L, attendance.getWorkingMinutes());
    }

    @Test
    void shouldMarkEmployeeLateAfterGracePeriod() {
        Attendance attendance = attendance(
                LocalTime.of(9, 16), LocalTime.of(17, 0));

        attendanceCalculationService.calculateAttendanceMetrics(
                attendance, dayShift);

        assertTrue(attendance.getIsLate());
        assertFalse(attendance.getIsEarlyExit());
        assertEquals("LATE", attendance.getStatus());
        assertEquals(404L, attendance.getWorkingMinutes());
    }

    @Test
    void shouldMarkEmployeeAsEarlyExitWhenCheckingOutBeforeShiftEnd() {
        Attendance attendance = attendance(
                LocalTime.of(9, 0), LocalTime.of(16, 59));

        attendanceCalculationService.calculateAttendanceMetrics(
                attendance, dayShift);

        assertFalse(attendance.getIsLate());
        assertTrue(attendance.getIsEarlyExit());
        assertEquals("PRESENT", attendance.getStatus());
        assertEquals(419L, attendance.getWorkingMinutes());
    }

    @Test
    void shouldNotMarkEmployeeAsEarlyExitAtShiftEnd() {
        Attendance attendance = attendance(
                LocalTime.of(9, 0), LocalTime.of(17, 0));

        attendanceCalculationService.calculateAttendanceMetrics(
                attendance, dayShift);

        assertFalse(attendance.getIsLate());
        assertFalse(attendance.getIsEarlyExit());
        assertEquals("PRESENT", attendance.getStatus());
        assertEquals(420L, attendance.getWorkingMinutes());
    }

    @Test
    void shouldSetIncompleteStatusWhenEmployeeHasNotCheckedOutAndIsNotLate() {
        Attendance attendance = attendance(
                LocalTime.of(9, 0), null);

        attendanceCalculationService.calculateAttendanceMetrics(
                attendance, dayShift);

        assertFalse(attendance.getIsLate());
        assertFalse(attendance.getIsEarlyExit());
        assertEquals("INCOMPLETE", attendance.getStatus());
        assertEquals(0L, attendance.getWorkingMinutes());
    }

    @Test
    void shouldSetLateStatusWhenLateEmployeeHasNotCheckedOut() {
        Attendance attendance = attendance(
                LocalTime.of(9, 16), null);

        attendanceCalculationService.calculateAttendanceMetrics(
                attendance, dayShift);

        assertTrue(attendance.getIsLate());
        assertFalse(attendance.getIsEarlyExit());
        assertEquals("LATE", attendance.getStatus());
        assertEquals(0L, attendance.getWorkingMinutes());
    }

    @Test
    void shouldHandleOvernightShiftWithoutEarlyExitAtShiftEnd() {
        Shift nightShift = new Shift();
        nightShift.setName("Night Shift");
        nightShift.setStartTime(LocalTime.of(22, 0));
        nightShift.setEndTime(LocalTime.of(6, 0));
        nightShift.setBreakDurationMinutes(30);

        Attendance attendance = attendance(
                LocalTime.of(22, 0), LocalTime.of(6, 0));

        attendanceCalculationService.calculateAttendanceMetrics(
                attendance, nightShift);

        assertFalse(attendance.getIsLate());
        assertFalse(attendance.getIsEarlyExit());
        assertEquals("PRESENT", attendance.getStatus());
        assertEquals(450L, attendance.getWorkingMinutes());
    }

    @Test
    void shouldMarkOvernightShiftCheckoutBeforeShiftEndAsEarlyExit() {
        Shift nightShift = new Shift();
        nightShift.setName("Night Shift");
        nightShift.setStartTime(LocalTime.of(22, 0));
        nightShift.setEndTime(LocalTime.of(6, 0));
        nightShift.setBreakDurationMinutes(30);

        Attendance attendance = attendance(
                LocalTime.of(22, 0), LocalTime.of(5, 59));

        attendanceCalculationService.calculateAttendanceMetrics(
                attendance, nightShift);

        assertFalse(attendance.getIsLate());
        assertTrue(attendance.getIsEarlyExit());
        assertEquals("PRESENT", attendance.getStatus());
        assertEquals(449L, attendance.getWorkingMinutes());
    }

    @Test
    void shouldSetPresentStatusWhenShiftIsNull() {
        Attendance attendance = attendance(
                LocalTime.of(9, 0), LocalTime.of(17, 0));

        attendanceCalculationService.calculateAttendanceMetrics(
                attendance, null);

        assertEquals("PRESENT", attendance.getStatus());
    }

    private Attendance attendance(
            LocalTime checkIn, LocalTime checkOut) {

        Attendance attendance = new Attendance();
        attendance.setCheckInTime(checkIn);
        attendance.setCheckOutTime(checkOut);

        return attendance;
    }
}
