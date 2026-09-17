package org.smart.meal.user.controller;

import jakarta.validation.Valid;
import org.smart.meal.user.dto.CreateUserRequest;
import org.smart.meal.user.dto.UserResponse;
import org.smart.meal.user.service.UserService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse createUser(@Valid @RequestBody CreateUserRequest request) {
        return userService.createUser(request);
    }
}
