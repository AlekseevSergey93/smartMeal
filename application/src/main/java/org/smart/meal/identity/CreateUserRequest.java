package org.smart.meal.identity;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param locale preferred language ({@code en} / {@code ru}); optional, defaults to the request language
 */
public record CreateUserRequest (

    @NotBlank
    @Email
    String email,

    @NotBlank
    @Size(min = 8, max = 100)
    String password,

    String locale
) {}
