package com.rufiya.invoiceverifier.exception;

/** Thrown when the local AI model cannot be used (not running, too slow, or an unusable answer). */
public class AiExtractionException extends RuntimeException {
    public AiExtractionException(String message) {
        super(message);
    }
}
