package com.asdrucorp.intellip.language;

/**
 * A problem found in a document. Offsets are absolute document offsets, end exclusive.
 * {@code line} is zero-based.
 */
public record Diagnostic(int line, int start, int end, String message, Severity severity) {

    public enum Severity { ERROR, WARNING }

    public int length() {
        return end - start;
    }
}
