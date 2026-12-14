package org.smart.meal.identity;

public class UnsupportedLocaleException extends RuntimeException {

    public UnsupportedLocaleException(String locale) {
        super("Unsupported locale: " + locale);
    }
}
