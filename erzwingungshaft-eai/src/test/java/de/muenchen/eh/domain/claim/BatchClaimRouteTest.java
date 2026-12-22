package de.muenchen.eh.domain.claim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.muenchen.eh.infrastructure.db.service.ClaimService;
import java.util.List;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.ExchangeBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class BatchClaimRouteTest {

    @Test
    void claimSelectionReceivesFailedPdfIdentifiers() throws Exception {
        var context = new DefaultCamelContext();
        var service = mock(ClaimService.class);
        when(service.claimsForProcessing(any(Exchange.class))).thenReturn(List.of());
        context.getRegistry().bind("logServiceClaim", new ClaimLog());
        context.getRegistry().bind("addCollection", new CollectionCache());
        for (String processor : List.of("claimDataUnmarshaller", "claimContentDataEnricher", "claimXJustizXmlEnricher", "xtaMessage",
                "eAPLAddOutGoingExecutor")) {
            context.getRegistry().bind(processor, (Processor) exchange -> {
            });
        }
        context.addRoutes(new ClaimRouteBuilder(service) {
            {
                maxRedeliveries = 0;
                redeliveriesDelay = 0;
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:globalExceptionHandler").stop();
            }
        });
        context.start();
        try {
            Exchange input = ExchangeBuilder.anExchange(context)
                    .withProperty(ClaimService.EXCLUDED_IMPORT_DIRECTORIES, List.of("123_456_20240807")).build();
            context.createProducerTemplate().send(ClaimRouteBuilder.PROCESS_CLAIMS, input);
            var captor = ArgumentCaptor.forClass(Exchange.class);
            verify(service).claimsForProcessing(captor.capture());
            assertEquals(List.of("123_456_20240807"), captor.getValue().getProperty(ClaimService.EXCLUDED_IMPORT_DIRECTORIES));
        } finally {
            context.stop();
        }
    }

    public static class ClaimLog {
        public void logIllegalArgumentException(Exchange exchange) {
        }
    }

    public static class CollectionCache {
        public void clearCollectionCache() {
        }
    }
}
