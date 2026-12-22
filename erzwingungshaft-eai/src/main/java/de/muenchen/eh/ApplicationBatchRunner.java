package de.muenchen.eh;

import de.muenchen.eh.infrastructure.integration.xta.XtaRouteBuilder;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.RouteDefinition;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "batch", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ApplicationBatchRunner implements CommandLineRunner {

    private final ApplicationContext springContext;
    private final CamelContext camelContext;
    private final ConfigurableApplicationContext appContext;
    private final BatchCoordinator batchCoordinator;

    public ApplicationBatchRunner(
            ApplicationContext springContext,
            CamelContext camelContext,
            ConfigurableApplicationContext appContext,
            BatchCoordinator batchCoordinator) {
        this.springContext = springContext;
        this.camelContext = camelContext;
        this.appContext = appContext;
        this.batchCoordinator = batchCoordinator;
    }

    @Override
    public void run(String... args) throws Exception {

        springContext.getBeansOfType(RouteBuilder.class)
                .values()
                .forEach(rb -> {
                    try {
                        camelContext.addRoutes(rb);
                        log.info("Add route builder : {}", rb.getClass().getSimpleName());
                        List<RouteDefinition> routes = rb.getRoutes().getRoutes();
                        routes.forEach(route -> {
                            log.info("   add route : {}", route.getRouteId());
                        });

                    } catch (Exception e) {
                        throw new RuntimeException("Error adding route : " + rb, e);
                    }
                });

        try {
            camelContext.start();

            log.info("CamelContext started. Processing input snapshots ...");
            int failedPdfs = 0;
            Exception batchFailure = null;
            try {
                failedPdfs = batchCoordinator.run();
                log.info("... input snapshots and claim processing are done.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (Exception e) {
                batchFailure = e;
                log.error("Batch processing failed; the XTA status update will still run", e);
            }

            log.info("START XTA message status update: " +
                    "Give xta/gmm time to send messages, wait arbitrarily for 20 seconds. " +
                    "If that is not enough, restart the EAI after a certain period of time. " +
                    "Start status update ...");
            Thread.sleep(20000);
            camelContext.createProducerTemplate().sendBody(XtaRouteBuilder.BEPBO_REFRESH_MESSAGE_STATUS, null);
            log.info("... END XTA message status update.");
            if (batchFailure != null) {
                throw batchFailure;
            }
            if (failedPdfs > 0) {
                throw new IllegalStateException(failedPdfs + " PDF objects could not be processed");
            }

        } finally {
            try {
                camelContext.stop();
            } finally {
                log.info("Application terminates.");
                appContext.close();
            }
        }
    }

}
