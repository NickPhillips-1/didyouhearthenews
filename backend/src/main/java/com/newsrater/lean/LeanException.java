package com.newsrater.lean;

/** A CLI failure. {@code code} 1 is usage or validation. {@code code} 2 is the database or an unexpected error. */
final class LeanException extends RuntimeException {

    final int code;

    LeanException(int code, String message) {
        super(message);
        this.code = code;
    }
}
