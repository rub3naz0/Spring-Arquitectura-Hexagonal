package com.rubenazo.buscaConciertos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

@SpringBootApplication
public class BuscaConciertosApplication {

	public static void main(String[] args) {
		SpringApplication.run(BuscaConciertosApplication.class, args);
	}

	@Bean
	Clock clock() {
		return Clock.systemDefaultZone();
	}

	@Bean
	static BeanFactoryPostProcessor dataDirectoryInitializer() {
		return beanFactory -> {
			try {
				Files.createDirectories(Path.of("data/staging"));
			} catch (java.io.IOException e) {
				throw new RuntimeException("Cannot create data directory", e);
			}
		};
	}
}
