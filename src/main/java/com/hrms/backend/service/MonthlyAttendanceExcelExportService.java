
package com.hrms.backend.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import com.hrms.backend.entity.Attendance;
import com.hrms.backend.repository.AttendanceRepository;

@Service
public class MonthlyAttendanceExcelExportService {

    private final AttendanceRepository attendanceRepository;

    public MonthlyAttendanceExcelExportService(
            AttendanceRepository attendanceRepository) {
        this.attendanceRepository = attendanceRepository;
    }

    public byte[] generateMonthlyAttendanceReport(int year, int month)
            throws IOException {

        if (month < 1 || month > 12) {
            throw new IllegalArgumentException(
                    "Month must be between 1 and 12");
        }

        LocalDate startDate = LocalDate.of(year, month, 1);
        LocalDate endDate = startDate.withDayOfMonth(
                startDate.lengthOfMonth());

        List<Attendance> attendanceRecords =
                attendanceRepository.findByAttendanceDateBetween(
                        startDate, endDate);

        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream outputStream =
                     new ByteArrayOutputStream()) {

            Sheet sheet = workbook.createSheet("Monthly Attendance");

            // Header style
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);

            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(headerFont);

            // Create header row
            Row headerRow = sheet.createRow(0);

            String[] headers = {
                    "Employee ID",
                    "Employee Code",
                    "Employee Name",
                    "Department",
                    "Attendance Date",
                    "Check In Time",
                    "Check Out Time",
                    "Working Minutes",
                    "Attendance Status",
                    "Late",
                    "Early Exit"
            };

            for (int i = 0; i < headers.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers[i]);
                cell.setCellStyle(headerStyle);
            }

            // Populate attendance data
            int rowNumber = 1;

            for (Attendance attendance : attendanceRecords) {

                Row row = sheet.createRow(rowNumber++);

                var employee = attendance.getEmployee();

                row.createCell(0).setCellValue(
                        employee.getId() != null
                                ? employee.getId()
                                : 0);

                row.createCell(1).setCellValue(
                        employee.getEmployeeCode() != null
                                ? employee.getEmployeeCode()
                                : "");

                row.createCell(2).setCellValue(
                        employee.getFullName() != null
                                ? employee.getFullName()
                                : "");

                row.createCell(3).setCellValue(
                        employee.getDepartment() != null
                                ? employee.getDepartment()
                                : "General");

                row.createCell(4).setCellValue(
                        attendance.getAttendanceDate() != null
                                ? attendance.getAttendanceDate().toString()
                                : "");

                row.createCell(5).setCellValue(
                        attendance.getCheckInTime() != null
                                ? attendance.getCheckInTime().toString()
                                : "");

                row.createCell(6).setCellValue(
                        attendance.getCheckOutTime() != null
                                ? attendance.getCheckOutTime().toString()
                                : "");

                row.createCell(7).setCellValue(
                        attendance.getWorkingMinutes() != null
                                ? attendance.getWorkingMinutes()
                                : 0);

                row.createCell(8).setCellValue(
                        attendance.getStatus() != null
                                ? attendance.getStatus()
                                : "");

                row.createCell(9).setCellValue(
                        Boolean.TRUE.equals(attendance.getIsLate())
                                ? "Yes"
                                : "No");

                row.createCell(10).setCellValue(
                        Boolean.TRUE.equals(
                                attendance.getIsEarlyExit())
                                ? "Yes"
                                : "No");
            }

            // Adjust column widths
            for (int i = 0; i < headers.length; i++) {
                sheet.autoSizeColumn(i);
            }

            workbook.write(outputStream);

            return outputStream.toByteArray();
        }
    }
}
