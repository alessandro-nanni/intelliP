package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.gamelog.LogTailer;
import com.asdrucorp.intellip.gamelog.PollingLogTailer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the plain-Java game log model ({@code gamelog/}) into Spring. */
@Configuration(proxyBeanMethods = false)
public class GameLogConfiguration {

    @Bean
    public LogTailer.Factory logTailers() {
        return PollingLogTailer::start;
    }
}
