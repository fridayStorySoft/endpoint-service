package com.common.exception;

/**
 * The record does not exist, or it is not the caller's — answered with {@code 404} in both cases so ids of
 * other users cannot be probed.
 */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
