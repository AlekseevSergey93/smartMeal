package org.smart.meal.optimization;

public class InvalidProductChoice extends RuntimeException {
    public InvalidProductChoice() {
        super("Product unavailable or incompatible with this shopping item");
    }
}
