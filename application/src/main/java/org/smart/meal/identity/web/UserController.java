package org.smart.meal.identity.web;

import jakarta.validation.Valid;
import org.smart.meal.i18n.AppLocale;
import org.smart.meal.identity.CreateUserRequest;
import org.smart.meal.identity.UserResponse;
import org.smart.meal.identity.UserService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /** Registration; without {@code locale} in the body the user's language is taken from Accept-Language. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse createUser(@Valid @RequestBody CreateUserRequest request, Locale locale) {
        return userService.createUser(request, AppLocale.from(locale));
    }
}
