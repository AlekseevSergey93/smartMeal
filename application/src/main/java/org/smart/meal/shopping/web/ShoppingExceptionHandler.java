package org.smart.meal.shopping.web;

import org.smart.meal.shopping.ShoppingListNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = ShoppingExceptionHandler.class)
class ShoppingExceptionHandler {

    @ExceptionHandler(ShoppingListNotFoundException.class)
    ProblemDetail handleNotFound(ShoppingListNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }
}
