package de.muenchen.eh.infrastructure.common;

import org.apache.camel.Exchange;

/** Makes failures of a nested Camel route visible to its caller. */
public final class ExchangeResult {

    private ExchangeResult() {
    }

    public static void throwIfFailed(Exchange exchange) throws Exception {
        Exception error = exchange.getException();
        if (error == null) {
            error = exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
        }
        if (error != null) {
            throw error;
        }
    }

    /** Use for nested routes where a route stop cannot be a successful result. */
    public static void throwIfFailed(Exchange exchange, String stoppedMessage) throws Exception {
        throwIfFailed(exchange);
        if (exchange.isRouteStop()) {
            throw new IllegalStateException(stoppedMessage);
        }
    }
}
