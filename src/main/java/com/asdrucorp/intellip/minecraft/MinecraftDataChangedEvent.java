package com.asdrucorp.intellip.minecraft;

import com.asdrucorp.intellip.language.LanguageSupport;

/** Published when a new command grammar is active, e.g. after the data generator finished. */
public record MinecraftDataChangedEvent(LanguageSupport languageSupport) {
}
