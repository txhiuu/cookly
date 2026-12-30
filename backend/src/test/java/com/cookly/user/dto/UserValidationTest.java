package com.cookly.user.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class UserValidationTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void initValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @Test
    void shouldRejectInvalidCreateUserFields() {
        CreateUserRequest invalid = new CreateUserRequest("not-an-email", "ab", "123", " ");

        Set<ConstraintViolation<CreateUserRequest>> violations = validator.validate(invalid);
        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .contains("email", "username", "rawPassword", "fullName");
    }

    @Test
    void shouldAcceptValidCreateUserWithNullUsername() {
        CreateUserRequest valid = new CreateUserRequest("chef@cookly.vn", null, "ValidPass123", "Chef An");

        Set<ConstraintViolation<CreateUserRequest>> violations = validator.validate(valid);
        assertThat(violations).isEmpty();
    }

    @Test
    void shouldRejectInvalidUpdateProfileFields() {
        UpdateUserProfileRequest invalid = new UpdateUserProfileRequest("bad space", "", null, null);

        Set<ConstraintViolation<UpdateUserProfileRequest>> violations = validator.validate(invalid);
        assertThat(violations).extracting(v -> v.getPropertyPath().toString())
                .contains("username", "fullName");
    }

    @Test
    void shouldNeverExposeSensitiveFieldsInUserResponseDtos() {
        Set<String> userResponseFields = Arrays.stream(UserResponse.class.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(java.util.stream.Collectors.toSet());
        Set<String> summaryResponseFields = Arrays.stream(UserSummaryResponse.class.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(java.util.stream.Collectors.toSet());

        assertThat(userResponseFields)
                .contains("adminVersion")
                .doesNotContain("passwordHash", "password", "rawPassword", "deletedAt", "authVersion", "refreshToken", "tokenHash");
        assertThat(summaryResponseFields)
                .doesNotContain("passwordHash", "password", "email", "deletedAt", "authVersion", "refreshToken", "tokenHash");
    }
}
