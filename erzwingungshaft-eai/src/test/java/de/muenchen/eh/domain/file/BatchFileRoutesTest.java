package de.muenchen.eh.domain.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.ExchangeBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.aws2.s3.AWS2S3Constants;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

class BatchFileRoutesTest {

    @Test
    void metadataSplitFailureIsVisibleToBatchCoordinator() throws Exception {
        var context = context();
        var processed = new AtomicInteger();
        context.getRegistry().bind("importDataEnricher", (Processor) exchange -> {
            if ("bad".equals(exchange.getMessage().getBody(String.class))) {
                throw new IllegalArgumentException("bad metadata");
            }
            processed.incrementAndGet();
        });
        context.getRegistry().bind("claimMetadataFile", (Processor) exchange -> {
        });
        context.getRegistry().bind("documentImport", (Processor) exchange -> {
        });
        context.getRegistry().bind("logServiceImport", new ImportLog());
        context.start();
        try {
            Exchange input = ExchangeBuilder.anExchange(context).withBody("first\nbad\nlast").build();
            Exchange result = context.createProducerTemplate().send(FileImportRouteBuilder.IMPORT_METADATA, input);
            assertNotNull(result.getProperty(Exchange.EXCEPTION_CAUGHT));
            assertEquals(1, processed.get());
        } finally {
            context.stop();
        }
    }

    @Test
    void batchPdfRouteCompletesWithoutAggregationTimeout() throws Exception {
        var context = context();
        var processed = new AtomicInteger();
        context.getRegistry().bind("importDataEnricher", (Processor) exchange -> {
        });
        context.getRegistry().bind("claimMetadataFile", (Processor) exchange -> {
        });
        context.getRegistry().bind("documentImport", (Processor) exchange -> processed.incrementAndGet());
        context.getRegistry().bind("logServiceImport", new ImportLog());
        context.start();
        try {
            var producer = context.createProducerTemplate();
            for (int i = 0; i < 2000; i++) {
                Exchange input = ExchangeBuilder.anExchange(context).withBody(new byte[] { 1 })
                        .withHeader(AWS2S3Constants.KEY, i + "_EH.pdf").build();
                Exchange result = producer.send(FileImportRouteBuilder.IMPORT_PDF, input);
                assertNull(result.getException());
                assertNull(result.getProperty(Exchange.EXCEPTION_CAUGHT));
            }
            assertEquals(2000, processed.get());
        } finally {
            context.stop();
        }
    }

    private DefaultCamelContext context() throws Exception {
        var context = new DefaultCamelContext();
        var properties = new Properties();
        properties.setProperty("xjustiz.interface.file.file-output", "mock:metadata-backup");
        properties.setProperty("xjustiz.interface.pdf.file-output", "mock:pdf-backup");
        context.getPropertiesComponent().setInitialProperties(properties);
        context.getRegistry().bind("logServiceClaim", new ClaimLog());
        context.addRoutes(new FileImportRouteBuilder() {
            {
                batchEnabled = true;
                lineBreak = "\n";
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
        return context;
    }

    public static class ImportLog {
        public void logClaimImport(Exchange exchange) {
        }

        public void logPdfImport(Exchange exchange) {
        }
    }

    public static class ClaimLog {
        public void logIllegalArgumentException(Exchange exchange) {
        }
    }
}
