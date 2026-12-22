package de.muenchen.eh.domain.file;

import de.muenchen.eh.BaseRouteBuilder;
import de.muenchen.eh.domain.claim.ClaimRouteBuilder;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.apache.camel.LoggingLevel;
import org.apache.camel.model.dataformat.BindyType;
import org.apache.camel.processor.aggregate.GroupedBodyAggregationStrategy;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class FileImportRouteBuilder extends BaseRouteBuilder {

    @Value("${batch.pdf-consume-completion-timeout:2000}")
    protected String pdfConsumeCompletionTimeout;

    @Value("${batch.enabled:true}")
    protected boolean batchEnabled;

    public static final String IMPORT_METADATA = "direct:batchImportMetadata";
    public static final String IMPORT_PDF = "direct:batchImportPdf";
    public static final String CLAIM_IMPORT_DATA_UNMARSHALL = "direct:claimImportDataUnmarshall";
    public static final String S3_UPLOAD = "direct:s3upload";

    @Override
    public void configure() {

        super.configure();

        // spotless:off
        var metadataRoute = from(batchEnabled ? IMPORT_METADATA : "{{xjustiz.interface.file.consume}}")
                .routeId("generate-import-files")
                .convertBodyTo(String.class, StandardCharsets.ISO_8859_1.name())
                .split(body().tokenize(lineBreak), new GroupedBodyAggregationStrategy())
                    .stopOnException()
                    .process("importDataEnricher")
                    .process("claimMetadataFile")
                    .bean("logServiceImport", "logClaimImport")
                .end()
                .log(LoggingLevel.INFO, "de.muenchen.eh", "'${body.size}' claims imported.");
        if (!batchEnabled) {
            metadataRoute.onCompletion()
                    .onCompleteOnly()
                    .process(exchange -> {
                        exchange.getContext().getRouteController().startRoute("import-pdfs");
                      })
                .end();
        }

        from(CLAIM_IMPORT_DATA_UNMARSHALL).routeId("import-data-unmarshall")
                .unmarshal().bindy(BindyType.Fixed, ImportClaimIdentifierData.class);

        from(S3_UPLOAD).routeId("s3-upload")
                .to("{{xjustiz.interface.file.file-output}}");

        var pdfRoute = from(batchEnabled ? IMPORT_PDF : "{{xjustiz.interface.pdf.consume}}")
                .routeId("import-pdfs")
                .autoStartup(batchEnabled)
                .idempotentConsumer(simple("${header.CamelAwsS3Key}"), MemoryIdempotentRepository.memoryIdempotentRepository(5000))
                .process(new S3ObjectName())
                .toD("{{xjustiz.interface.pdf.file-output}}")
                .bean("logServiceImport", "logPdfImport")
                .process("documentImport");
        if (!batchEnabled) {
            pdfRoute.aggregate(constant(true), new GroupedBodyAggregationStrategy())
                    .completionTimeout(pdfConsumeCompletionTimeout)
                    .bean("importEntityCache", "statistic")
                    .log(LoggingLevel.INFO, "de.muenchen.eh", "'${body.size}' pdf files imported.")
                    .to(ClaimRouteBuilder.PROCESS_CLAIMS).id("process-claims");
        }
        // spotless:on

    }

}
