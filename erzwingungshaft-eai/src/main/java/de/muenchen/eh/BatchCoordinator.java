package de.muenchen.eh;

import de.muenchen.eh.domain.claim.ClaimRouteBuilder;
import de.muenchen.eh.domain.file.FileImportRouteBuilder;
import de.muenchen.eh.domain.identifier.IdentifierRouteBuilder;
import de.muenchen.eh.infrastructure.common.ExchangeResult;
import de.muenchen.eh.infrastructure.common.FileNameUtils;
import de.muenchen.eh.infrastructure.db.ImportEntityCache;
import de.muenchen.eh.infrastructure.db.service.ClaimService;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.ExchangeBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Coordinates each finite input snapshot before invoking claim processing. */
@Slf4j
@Component
public class BatchCoordinator {

    private final CamelContext camelContext;
    private final S3BatchImporter importer;
    private final ImportEntityCache importEntityCache;
    private final String identifierInput;
    private final String metadataInput;
    private final String pdfInput;

    public BatchCoordinator(CamelContext camelContext, S3BatchImporter importer, ImportEntityCache importEntityCache,
            @Value("${xjustiz.interface.file.identifier-input}") String identifierInput,
            @Value("${xjustiz.interface.file.consume}") String metadataInput,
            @Value("${xjustiz.interface.pdf.consume}") String pdfInput) {
        this.camelContext = camelContext;
        this.importer = importer;
        this.importEntityCache = importEntityCache;
        this.identifierInput = identifierInput;
        this.metadataInput = metadataInput;
        this.pdfInput = pdfInput;
    }

    /** Runs both input workflows independently and returns the number of failed PDF objects. */
    public int run() throws Exception {
        ProducerTemplate producer = camelContext.createProducerTemplate();
        try {
            Exception identifierFailure = null;
            try {
                S3BatchImporter.Result identifiers = importer.importObjects(identifierInput, IdentifierRouteBuilder.IMPORT_IDENTIFIERS, producer);
                logResult("Identifier", identifiers);
                if (identifiers.failed() > 0) {
                    throw new IllegalStateException(identifiers.failed() + " identifier input objects could not be processed");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (Exception e) {
                identifierFailure = e;
                log.error("Identifier processing failed; continuing with metadata and PDF processing", e);
            }

            int failedPdfs = 0;
            Exception importFailure = null;
            try {
                failedPdfs = importClaims(producer);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (identifierFailure != null) {
                    e.addSuppressed(identifierFailure);
                }
                throw e;
            } catch (Exception e) {
                importFailure = e;
            }

            if (identifierFailure != null) {
                if (importFailure != null && importFailure != identifierFailure) {
                    identifierFailure.addSuppressed(importFailure);
                } else if (failedPdfs > 0) {
                    identifierFailure.addSuppressed(new IllegalStateException(failedPdfs + " PDF objects could not be processed"));
                }
                throw identifierFailure;
            }
            if (importFailure != null) {
                throw importFailure;
            }
            return failedPdfs;
        } finally {
            producer.stop();
        }
    }

    private int importClaims(ProducerTemplate producer) throws Exception {
        S3BatchImporter.Result metadata = importer.importObjects(metadataInput, FileImportRouteBuilder.IMPORT_METADATA, producer);
        logResult("Metadata", metadata);
        if (metadata.failed() > 0) {
            throw new IllegalStateException("Metadata input processing failed; PDF import was not started");
        }

        S3BatchImporter.Result pdfs = importer.importObjects(pdfInput, FileImportRouteBuilder.IMPORT_PDF, producer);
        logResult("PDF", pdfs);
        importEntityCache.statistic();

        List<String> failedIdentifiers = new ArrayList<>();
        for (String key : pdfs.failedKeys()) {
            try {
                failedIdentifiers.add(FileNameUtils.getIdentifier(key));
            } catch (IllegalArgumentException e) {
                // If a failed PDF cannot be mapped to a case, do not risk sending an incomplete case.
                log.error("Cannot identify case for failed PDF {}; claim processing is skipped", key);
                return pdfs.failed();
            }
        }
        Exchange request = ExchangeBuilder.anExchange(camelContext)
                .withProperty(ClaimService.EXCLUDED_IMPORT_DIRECTORIES, failedIdentifiers).build();
        Exchange result = producer.send(ClaimRouteBuilder.PROCESS_CLAIMS, request);
        ExchangeResult.throwIfFailed(result);
        return pdfs.failed();
    }

    private void logResult(String stage, S3BatchImporter.Result result) {
        log.info("{} batch: {} found, {} processed, {} failed, {} skipped", stage,
                result.found(), result.completed(), result.failed(), result.skipped());
    }
}
