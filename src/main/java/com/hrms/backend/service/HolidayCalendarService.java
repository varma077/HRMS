package com.hrms.backend.service;

import java.time.LocalDate;
import java.time.Year;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hrms.backend.entity.Employee;
import com.hrms.backend.entity.Holiday;
import com.hrms.backend.entity.Organization;
import com.hrms.backend.repository.EmployeeRepository;
import com.hrms.backend.repository.HolidayRepository;
import com.hrms.backend.repository.OrganizationRepository;

@Service
public class HolidayCalendarService {

    private final HolidayRepository holidayRepository;
    private final OrganizationRepository organizationRepository;
    private final EmployeeRepository employeeRepository;

    public HolidayCalendarService(
            HolidayRepository holidayRepository,
            OrganizationRepository organizationRepository,
            EmployeeRepository employeeRepository) {
        this.holidayRepository = holidayRepository;
        this.organizationRepository = organizationRepository;
        this.employeeRepository = employeeRepository;
    }

    @Transactional(readOnly = true)
    public List<Holiday> getActiveHolidaysForYear(Integer year) {
        int targetYear = (year == null) ? Year.now().getValue() : year;
        LocalDate startDate = LocalDate.of(targetYear, 1, 1);
        LocalDate endDate = LocalDate.of(targetYear, 12, 31);

        return holidayRepository.findByHolidayDateBetweenAndActiveTrue(
                startDate, endDate);
    }

    @Transactional(readOnly = true)
    public List<Holiday> getOrganizationHolidaysForYear(
            Long organizationId, Integer year) {
        int targetYear = (year == null) ? Year.now().getValue() : year;
        LocalDate startDate = LocalDate.of(targetYear, 1, 1);
        LocalDate endDate = LocalDate.of(targetYear, 12, 31);

        return holidayRepository.findByOrganization_IdAndHolidayDateBetween(
                organizationId, startDate, endDate);
    }

    @Transactional
    public Holiday createHoliday(
            Long organizationId, LocalDate holidayDate, String name) {
        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Organization not found"));

        validateHoliday(holidayDate, name);

        Holiday holiday = new Holiday();
        holiday.setOrganization(organization);
        holiday.setHolidayDate(holidayDate);
        holiday.setName(name.trim());
        holiday.setActive(true);

        return holidayRepository.save(holiday);
    }

    @Transactional
    public Holiday updateHoliday(
            Long holidayId, LocalDate holidayDate, String name, Boolean active) {
        Holiday holiday = holidayRepository.findById(holidayId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Holiday not found"));

        validateHoliday(holidayDate, name);

        holiday.setHolidayDate(holidayDate);
        holiday.setName(name.trim());

        if (active != null) {
            holiday.setActive(active);
        }

        return holidayRepository.save(holiday);
    }

    @Transactional
    public void deactivateHoliday(Long holidayId) {
        Holiday holiday = holidayRepository.findById(holidayId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Holiday not found"));

        holiday.setActive(false);
        holidayRepository.save(holiday);
    }

    @Transactional(readOnly = true)
    public long calculateDeductibleLeaveDays(
            Long employeeId, LocalDate startDate, LocalDate endDate) {

        Employee employee = employeeRepository.findById(employeeId).orElse(null);

        if (employee == null || employee.getOrganization() == null) {
            return java.time.temporal.ChronoUnit.DAYS
                    .between(startDate, endDate) + 1;
        }

        List<Holiday> holidays = holidayRepository
                .findByOrganization_IdAndHolidayDateBetweenAndActiveTrue(
                        employee.getOrganization().getId(),
                        startDate,
                        endDate);

        java.util.Set<LocalDate> holidayDates = new java.util.HashSet<>();

        for (Holiday holiday : holidays) {
            holidayDates.add(holiday.getHolidayDate());
        }

        long deductibleDays = 0;

        for (LocalDate date = startDate;
             !date.isAfter(endDate);
             date = date.plusDays(1)) {

            if (!holidayDates.contains(date)) {
                deductibleDays++;
            }
        }

        return deductibleDays;
    }

    private void validateHoliday(LocalDate holidayDate, String name) {
        if (holidayDate == null) {
            throw new IllegalArgumentException("holidayDate is required");
        }

        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("name is required");
        }
    }
}