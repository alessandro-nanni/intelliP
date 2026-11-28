package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.misode.MisodeCatalog;
import com.asdrucorp.intellip.misode.MisodeGeneratorSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.nio.file.Path;

/** Wires the plain-Java misode model ({@code misode/}) into Spring. */
@Configuration(proxyBeanMethods = false)
public class MisodeConfiguration {

    @Bean
    public MisodeGeneratorSource misodeGenerators(IntelliPProperties properties) {
        Path cache = Path.of(System.getProperty("user.home"), ".intellip", "misode", "config.json");
        return MisodeCatalog.overHttp(URI.create(properties.misode().configUrl()), cache);
    }
}
