package com.hrms.backend.repository;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.hrms.backend.entity.Holiday;

@Repository
public interface HolidayRepository extends JpaRepository<Holiday, Long> {

    List<Holiday> findByOrganization_IdAndHolidayDateBetweenAndActiveTrue(
            Long organizationId,
            LocalDate startDate,
            LocalDate endDate
    );

    List<Holiday> findByHolidayDateBetweenAndActiveTrue(
            LocalDate startDate,
            LocalDate endDate
    );

    List<Holiday> findByOrganization_IdAndHolidayDateBetween(
            Long organizationId,
            LocalDate startDate,
            LocalDate endDate
    );
}