package com.hrms.backend.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class IndianMobileValidator
        implements ConstraintValidator<ValidIndianMobile, String> {

    private static final String MOBILE_PATTERN = "^[6-9][0-9]{9}$";

    @Override
    public boolean isValid(
            String value,
            ConstraintValidatorContext context) {

        if (value == null || value.isBlank()) {
            return true;
        }

        return value.matches(MOBILE_PATTERN);
    }
}