package com.asdrucorp.intellip.presenter;

/** IDE color themes. The view decides how each one looks. */
public enum Theme {
    DARCULA, INTELLIJ, INTELLIJ_DARK;

    public static Theme fromConfig(String value) {
        if ("intellij".equalsIgnoreCase(value) || "light".equalsIgnoreCase(value)) {
            return INTELLIJ;
        }
        if ("intellij-dark".equalsIgnoreCase(value) || "intellij_dark".equalsIgnoreCase(value)) {
            return INTELLIJ_DARK;
        }
        return DARCULA;
    }
}
