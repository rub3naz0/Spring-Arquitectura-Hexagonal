package com.rubenazo.buscaConciertos.scraper.adapters.in;

import com.rubenazo.buscaConciertos.scraper.application.ports.in.RecurringSyncInputPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Profile("recurring")
@Component
public class RecurringSyncRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RecurringSyncRunner.class);

    private final RecurringSyncInputPort recurringSyncInputPort;
    private final ApplicationContext context;

    public RecurringSyncRunner(RecurringSyncInputPort recurringSyncInputPort, ApplicationContext context) {
        this.recurringSyncInputPort = recurringSyncInputPort;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("Starting recurring sync scraper run");
        try {
            recurringSyncInputPort.execute();
            log.info("Recurring sync completed successfully");
            System.exit(0);
        } catch (Exception e) {
            log.error("Recurring sync failed with fatal error", e);
            System.exit(1);
        }
    }
}
