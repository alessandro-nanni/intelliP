package com.asdrucorp.intellip.presenter;

/** IDE color themes. The view decides how each one looks. */
public enum Theme {
    DARCULA, INTELLIJ;

    public static Theme fromConfig(String value) {
        return "intellij".equalsIgnoreCase(value) || "light".equalsIgnoreCase(value) ? INTELLIJ : DARCULA;
    }
}
