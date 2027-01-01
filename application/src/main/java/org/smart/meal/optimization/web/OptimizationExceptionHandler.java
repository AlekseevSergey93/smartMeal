package org.smart.meal.optimization.web;

import org.smart.meal.identity.UserNotFoundException;
import org.smart.meal.optimization.InvalidProductChoice;
import org.smart.meal.shopping.ShoppingListNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = OptimizationExceptionHandler.class)
class OptimizationExceptionHandler {

    @ExceptionHandler(InvalidProductChoice.class)
    ProblemDetail handleInvalidChoice(InvalidProductChoice e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler({ShoppingListNotFoundException.class, UserNotFoundException.class})
    ProblemDetail handleNotFound(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }
}
