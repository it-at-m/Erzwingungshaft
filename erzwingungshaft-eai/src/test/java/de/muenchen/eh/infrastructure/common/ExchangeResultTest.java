package de.muenchen.eh.infrastructure.common;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.muenchen.eh.StopExchange;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.camel.Exchange;
import org.apache.camel.builder.ExchangeBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

class ExchangeResultTest {

    private final DefaultCamelContext context = new DefaultCamelContext();

    @Test
    void ordinaryRouteStopIsNotAnError() {
        Exchange exchange = ExchangeBuilder.anExchange(context).build();
        exchange.setRouteStop(true);

        assertDoesNotThrow(() -> ExchangeResult.throwIfFailed(exchange));
    }

    @Test
    void stoppedNestedRouteThrowsWithContextualMessage() {
        Exchange exchange = ExchangeBuilder.anExchange(context).build();
        exchange.setRouteStop(true);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> ExchangeResult.throwIfFailed(exchange, "Metadata upload stopped"));
        assertEquals("Metadata upload stopped", error.getMessage());
    }

    @Test
    void originalExceptionTakesPrecedenceOverFailureStop() {
        Exchange exchange = ExchangeBuilder.anExchange(context).build();
        Exception original = new IllegalArgumentException("original failure");
        exchange.setProperty(Exchange.EXCEPTION_CAUGHT, original);
        exchange.setRouteStop(true);

        assertSame(original, assertThrows(Exception.class, () -> ExchangeResult.throwIfFailed(exchange, "failed stop")));
    }

    @Test
    void activeExchangeWithoutExceptionIsSuccessful() {
        Exchange exchange = ExchangeBuilder.anExchange(context).build();
        assertDoesNotThrow(() -> ExchangeResult.throwIfFailed(exchange, "failed stop"));
    }

    @Test
    void handledCamelExceptionIsLoggedBeforeTheResultIsChecked() throws Exception {
        AtomicInteger logged = new AtomicInteger();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                onException(IllegalStateException.class).handled(true)
                        .process(exchange -> logged.incrementAndGet()).process(new StopExchange());
                from("direct:failure").process(exchange -> {
                    throw new IllegalStateException("child failed");
                });
                from("direct:normal-stop").stop();
            }
        });
        context.start();
        try {
            var producer = context.createProducerTemplate();
            Exchange failure = producer.send("direct:failure", ExchangeBuilder.anExchange(context).build());
            assertEquals(1, logged.get());
            assertTrue(failure.isRouteStop());
            assertEquals("child failed", assertThrows(IllegalStateException.class, () -> ExchangeResult.throwIfFailed(failure)).getMessage());
            assertEquals(1, logged.get());

            Exchange normal = producer.send("direct:normal-stop", ExchangeBuilder.anExchange(context).build());
            assertDoesNotThrow(() -> ExchangeResult.throwIfFailed(normal));
        } finally {
            context.stop();
        }
    }
}
