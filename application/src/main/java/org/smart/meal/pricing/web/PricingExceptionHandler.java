package org.smart.meal.pricing.web;

import org.smart.meal.pricing.InvalidMatchDecisionException;
import org.smart.meal.pricing.StoreNotFoundException;
import org.smart.meal.pricing.StoreProductNotFoundException;
import org.smart.meal.pricing.StoreSyncConflictException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = PricingExceptionHandler.class)
class PricingExceptionHandler {

    @ExceptionHandler(StoreProductNotFoundException.class)
    ProblemDetail handleNotFound(StoreProductNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(StoreNotFoundException.class)
    ProblemDetail handleStoreNotFound(StoreNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(StoreSyncConflictException.class)
    ProblemDetail handleSyncConflict(StoreSyncConflictException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(InvalidMatchDecisionException.class)
    ProblemDetail handleInvalidDecision(InvalidMatchDecisionException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
    }
}
