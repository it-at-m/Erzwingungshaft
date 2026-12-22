package de.muenchen.eh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.muenchen.eh.domain.claim.ClaimRouteBuilder;
import de.muenchen.eh.domain.file.FileImportRouteBuilder;
import de.muenchen.eh.domain.identifier.IdentifierRouteBuilder;
import de.muenchen.eh.infrastructure.db.ImportEntityCache;
import de.muenchen.eh.infrastructure.db.service.ClaimService;
import java.util.List;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class BatchCoordinatorTest {

    @Test
    void processesEmptyMetadataAndPdfSnapshotsBeforeClaims() throws Exception {
        var context = mock(CamelContext.class);
        var producer = mock(ProducerTemplate.class);
        var importer = mock(S3BatchImporter.class);
        var cache = mock(ImportEntityCache.class);
        var empty = new S3BatchImporter.Result(0, 0, List.of(), 0);
        when(context.createProducerTemplate()).thenReturn(producer);
        when(importer.importObjects(any(String.class), any(String.class), eq(producer))).thenReturn(empty);
        when(producer.send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class))).thenAnswer(invocation -> invocation.getArgument(1));

        assertEquals(0, new BatchCoordinator(context, importer, cache, "identifiers", "metadata", "pdf").run());

        InOrder order = inOrder(importer, cache, producer);
        order.verify(importer).importObjects("identifiers", IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer);
        order.verify(importer).importObjects("metadata", FileImportRouteBuilder.IMPORT_METADATA, producer);
        order.verify(importer).importObjects("pdf", FileImportRouteBuilder.IMPORT_PDF, producer);
        order.verify(cache).statistic();
        order.verify(producer).send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class));
        order.verify(producer).stop();
    }

    @Test
    void metadataFailureDoesNotStartPdfImport() throws Exception {
        var context = mock(CamelContext.class);
        var producer = mock(ProducerTemplate.class);
        var importer = mock(S3BatchImporter.class);
        var cache = mock(ImportEntityCache.class);
        when(context.createProducerTemplate()).thenReturn(producer);
        when(importer.importObjects("identifiers", IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer))
                .thenReturn(new S3BatchImporter.Result(0, 0, List.of(), 0));
        when(importer.importObjects("metadata", FileImportRouteBuilder.IMPORT_METADATA, producer))
                .thenReturn(new S3BatchImporter.Result(1, 0, List.of("metadata"), 0));

        assertThrows(IllegalStateException.class, () -> new BatchCoordinator(context, importer, cache, "identifiers", "metadata", "pdf").run());
        verify(importer).importObjects("identifiers", IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer);
        verify(importer, never()).importObjects(eq("pdf"), any(String.class), eq(producer));
        verify(producer, never()).send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class));
        verify(producer).stop();
    }

    @Test
    void failedIdentifierDoesNotPreventPdfAndClaimProcessing() throws Exception {
        var context = mock(CamelContext.class);
        var producer = mock(ProducerTemplate.class);
        var importer = mock(S3BatchImporter.class);
        var cache = mock(ImportEntityCache.class);
        var empty = new S3BatchImporter.Result(0, 0, List.of(), 0);
        when(context.createProducerTemplate()).thenReturn(producer);
        when(importer.importObjects("identifiers", IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer))
                .thenReturn(new S3BatchImporter.Result(1, 0, List.of("identifier-input"), 0));
        when(importer.importObjects("metadata", FileImportRouteBuilder.IMPORT_METADATA, producer)).thenReturn(empty);
        when(importer.importObjects("pdf", FileImportRouteBuilder.IMPORT_PDF, producer)).thenReturn(empty);
        when(producer.send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class))).thenAnswer(invocation -> invocation.getArgument(1));

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> new BatchCoordinator(context, importer, cache, "identifiers", "metadata", "pdf").run());

        assertEquals("1 identifier input objects could not be processed", error.getMessage());
        InOrder order = inOrder(importer, cache, producer);
        order.verify(importer).importObjects("identifiers", IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer);
        order.verify(importer).importObjects("metadata", FileImportRouteBuilder.IMPORT_METADATA, producer);
        order.verify(importer).importObjects("pdf", FileImportRouteBuilder.IMPORT_PDF, producer);
        order.verify(cache).statistic();
        order.verify(producer).send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class));
        order.verify(producer).stop();
    }

    @Test
    void identifierInputExceptionDoesNotPreventOtherStages() throws Exception {
        var context = mock(CamelContext.class);
        var producer = mock(ProducerTemplate.class);
        var importer = mock(S3BatchImporter.class);
        var cache = mock(ImportEntityCache.class);
        var original = new IllegalStateException("Identifier bucket unavailable");
        var empty = new S3BatchImporter.Result(0, 0, List.of(), 0);
        when(context.createProducerTemplate()).thenReturn(producer);
        when(importer.importObjects("identifiers", IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer)).thenThrow(original);
        when(importer.importObjects("metadata", FileImportRouteBuilder.IMPORT_METADATA, producer)).thenReturn(empty);
        when(importer.importObjects("pdf", FileImportRouteBuilder.IMPORT_PDF, producer)).thenReturn(empty);
        when(producer.send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class))).thenAnswer(invocation -> invocation.getArgument(1));

        assertSame(original, assertThrows(IllegalStateException.class,
                () -> new BatchCoordinator(context, importer, cache, "identifiers", "metadata", "pdf").run()));
        verify(importer).importObjects("metadata", FileImportRouteBuilder.IMPORT_METADATA, producer);
        verify(importer).importObjects("pdf", FileImportRouteBuilder.IMPORT_PDF, producer);
        verify(producer).send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class));
    }

    @Test
    void failuresInBothStagesAreReportedWithoutStartingPdfImport() throws Exception {
        var context = mock(CamelContext.class);
        var producer = mock(ProducerTemplate.class);
        var importer = mock(S3BatchImporter.class);
        var cache = mock(ImportEntityCache.class);
        var identifierFailure = new IllegalStateException("Identifier bucket unavailable");
        var metadataFailure = new IllegalStateException("Metadata bucket unavailable");
        when(context.createProducerTemplate()).thenReturn(producer);
        when(importer.importObjects("identifiers", IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer)).thenThrow(identifierFailure);
        when(importer.importObjects("metadata", FileImportRouteBuilder.IMPORT_METADATA, producer)).thenThrow(metadataFailure);

        Exception error = assertThrows(IllegalStateException.class,
                () -> new BatchCoordinator(context, importer, cache, "identifiers", "metadata", "pdf").run());

        assertSame(identifierFailure, error);
        assertEquals(1, error.getSuppressed().length);
        assertSame(metadataFailure, error.getSuppressed()[0]);
        verify(importer, never()).importObjects(eq("pdf"), any(String.class), eq(producer));
        verify(producer, never()).send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class));
        verify(producer).stop();
    }

    @Test
    void identifierAndPdfFailuresAreBothReportedAfterClaimProcessing() throws Exception {
        var context = mock(CamelContext.class);
        var producer = mock(ProducerTemplate.class);
        var importer = mock(S3BatchImporter.class);
        var cache = mock(ImportEntityCache.class);
        when(context.createProducerTemplate()).thenReturn(producer);
        when(importer.importObjects("identifiers", IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer))
                .thenReturn(new S3BatchImporter.Result(1, 0, List.of("identifier-input"), 0));
        when(importer.importObjects("metadata", FileImportRouteBuilder.IMPORT_METADATA, producer))
                .thenReturn(new S3BatchImporter.Result(0, 0, List.of(), 0));
        when(importer.importObjects("pdf", FileImportRouteBuilder.IMPORT_PDF, producer))
                .thenReturn(new S3BatchImporter.Result(2, 1, List.of("123_456_20240807_EH.pdf"), 0));
        when(producer.send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class))).thenAnswer(invocation -> invocation.getArgument(1));

        Exception error = assertThrows(IllegalStateException.class,
                () -> new BatchCoordinator(context, importer, cache, "identifiers", "metadata", "pdf").run());

        assertEquals(1, error.getSuppressed().length);
        assertEquals("1 PDF objects could not be processed", error.getSuppressed()[0].getMessage());
        verify(producer).send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class));
    }

    @Test
    void interruptedIdentifierProcessingDoesNotStartOtherStages() throws Exception {
        var context = mock(CamelContext.class);
        var producer = mock(ProducerTemplate.class);
        var importer = mock(S3BatchImporter.class);
        var cache = mock(ImportEntityCache.class);
        when(context.createProducerTemplate()).thenReturn(producer);
        when(importer.importObjects("identifiers", IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer))
                .thenThrow(new InterruptedException("interrupted"));

        try {
            assertThrows(InterruptedException.class, () -> new BatchCoordinator(context, importer, cache, "identifiers", "metadata", "pdf").run());
            assertTrue(Thread.currentThread().isInterrupted());
            verify(importer, never()).importObjects(eq("metadata"), any(String.class), eq(producer));
            verify(producer).stop();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void pdfFailuresAreReportedAfterClaimProcessing() throws Exception {
        var context = new DefaultCamelContext();
        var importer = mock(S3BatchImporter.class);
        var cache = mock(ImportEntityCache.class);
        var excluded = new java.util.concurrent.atomic.AtomicReference<List<String>>();
        // Use a real CamelContext for exchange construction, while keeping the routes isolated.
        context.addRoutes(new org.apache.camel.builder.RouteBuilder() {
            @Override
            public void configure() {
                from(ClaimRouteBuilder.PROCESS_CLAIMS).process(exchange -> {
                    @SuppressWarnings("unchecked")
                    List<String> value = exchange.getProperty(ClaimService.EXCLUDED_IMPORT_DIRECTORIES, List.class);
                    excluded.set(value);
                });
            }
        });
        context.start();
        try {
            when(importer.importObjects(any(String.class), any(String.class), any(ProducerTemplate.class)))
                    .thenReturn(new S3BatchImporter.Result(0, 0, List.of(), 0), new S3BatchImporter.Result(0, 0, List.of(), 0),
                            new S3BatchImporter.Result(2, 1, List.of("123_456_20240807_EH.pdf"), 0));
            assertEquals(1, new BatchCoordinator(context, importer, cache, "identifiers", "metadata", "pdf").run());
            assertEquals(List.of("123_456_20240807"), excluded.get());
            verify(cache).statistic();
        } finally {
            context.stop();
        }
    }

    @Test
    void unidentifiablePdfFailureDoesNotStartClaimProcessing() throws Exception {
        var context = mock(CamelContext.class);
        var producer = mock(ProducerTemplate.class);
        var importer = mock(S3BatchImporter.class);
        var cache = mock(ImportEntityCache.class);
        when(context.createProducerTemplate()).thenReturn(producer);
        when(importer.importObjects(any(String.class), any(String.class), eq(producer)))
                .thenReturn(new S3BatchImporter.Result(0, 0, List.of(), 0), new S3BatchImporter.Result(0, 0, List.of(), 0),
                        new S3BatchImporter.Result(1, 0, List.of("invalid.pdf"), 0));

        assertEquals(1, new BatchCoordinator(context, importer, cache, "identifiers", "metadata", "pdf").run());
        verify(cache).statistic();
        verify(producer, never()).send(eq(ClaimRouteBuilder.PROCESS_CLAIMS), any(Exchange.class));
    }
}
