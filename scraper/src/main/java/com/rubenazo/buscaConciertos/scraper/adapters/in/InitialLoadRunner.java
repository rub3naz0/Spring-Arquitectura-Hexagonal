package com.rubenazo.buscaConciertos.scraper.adapters.in;

import com.rubenazo.buscaConciertos.scraper.application.ports.in.InitialLoadInputPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Profile("initial")
@Component
public class InitialLoadRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InitialLoadRunner.class);

    private final InitialLoadInputPort initialLoadInputPort;
    private final ApplicationContext context;

    public InitialLoadRunner(InitialLoadInputPort initialLoadInputPort, ApplicationContext context) {
        this.initialLoadInputPort = initialLoadInputPort;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("Starting initial load scraper run");
        try {
            initialLoadInputPort.execute();
            log.info("Initial load completed successfully");
            System.exit(0);
        } catch (Exception e) {
            log.error("Initial load failed with fatal error", e);
            System.exit(1);
        }
    }
}
