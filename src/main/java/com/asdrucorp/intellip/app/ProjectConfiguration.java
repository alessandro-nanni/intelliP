package com.asdrucorp.intellip.app;

import com.asdrucorp.intellip.IntelliPProperties;
import com.asdrucorp.intellip.project.GitInitializer;
import com.asdrucorp.intellip.project.MinecraftWorlds;
import com.asdrucorp.intellip.project.PackLinker;
import com.asdrucorp.intellip.project.ProjectCreator;
import com.asdrucorp.intellip.project.ProjectGenerator;
import com.asdrucorp.intellip.project.ProjectService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/** Wires the plain-Java project model ({@code project/}) into Spring. */
@Configuration(proxyBeanMethods = false)
public class ProjectConfiguration {

    @Bean
    public ProjectCreator projectCreator() {
        return new ProjectService(new ProjectGenerator(), new GitInitializer(), new PackLinker());
    }

    @Bean
    public MinecraftWorlds minecraftWorlds(IntelliPProperties properties) {
        String configured = properties.projects().minecraftDir();
        return new MinecraftWorlds(configured.isBlank() ? MinecraftWorlds.defaultGameDirectory() : Path.of(configured));
    }
}
