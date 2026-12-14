package org.smart.meal.planning.web;

import org.smart.meal.identity.UserNotFoundException;
import org.smart.meal.planning.InvalidMealPlanException;
import org.smart.meal.planning.MealPlanGenerationException;
import org.smart.meal.planning.MealPlanNotFoundException;
import org.smart.meal.planning.MealPlanStateException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackageClasses = PlanningExceptionHandler.class)
class PlanningExceptionHandler {

    @ExceptionHandler({MealPlanNotFoundException.class, UserNotFoundException.class})
    ProblemDetail handleNotFound(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(InvalidMealPlanException.class)
    ProblemDetail handleBadRequest(InvalidMealPlanException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(MealPlanStateException.class)
    ProblemDetail handleState(MealPlanStateException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    /** Two concurrent changes of one plan: the later one is rejected. */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ProblemDetail handleConcurrentChange(ObjectOptimisticLockingFailureException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The meal plan was changed concurrently, retry");
    }

    @ExceptionHandler(MealPlanGenerationException.class)
    ProblemDetail handleGeneration(MealPlanGenerationException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
    }
}
