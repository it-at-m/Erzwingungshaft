package de.muenchen.eh.infrastructure.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.muenchen.eh.domain.file.ClaimMetadataFile;
import de.muenchen.eh.domain.file.ImportClaimIdentifierData;
import de.muenchen.eh.domain.file.ImportContentWrapper;
import de.muenchen.eh.domain.file.ImportDataEnricher;
import de.muenchen.eh.domain.identifier.IdentifierContentWrapper;
import de.muenchen.eh.domain.identifier.IdentifierOutputContent;
import de.muenchen.eh.domain.identifier.PscdDataExport;
import de.muenchen.eh.infrastructure.db.entity.EfileIdentifier;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.ExchangeBuilder;
import org.apache.camel.converter.stream.InputStreamCache;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class NestedRouteStopTest {

    private final DefaultCamelContext context = new DefaultCamelContext();

    @Test
    void stoppedMetadataUnmarshalDoesNotLeaveCallerRunning() {
        var processor = new ImportDataEnricher();
        var producer = stoppedProducer();
        ReflectionTestUtils.setField(processor, "unmarshalImportDataProducer", producer);
        Exchange caller = ExchangeBuilder.anExchange(context).withBody("metadata").build();

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> processor.process(caller));
        assertEquals("Metadata unmarshalling stopped before completion", error.getMessage());
        assertFalse(caller.isRouteStop());
    }

    @Test
    void stoppedMetadataUploadDoesNotLeaveCallerRunning() {
        var processor = new ClaimMetadataFile();
        ReflectionTestUtils.setField(processor, "s3Producer", stoppedProducer());
        var identifier = new ImportClaimIdentifierData();
        identifier.setEhgpid("123");
        identifier.setEhkassz("456");
        identifier.setPrintDate("20240807");
        var wrapper = new ImportContentWrapper();
        wrapper.setImportClaimIdentifierData(identifier);
        wrapper.setClaimRawData("metadata");
        Exchange caller = ExchangeBuilder.anExchange(context).withBody(wrapper).build();

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> processor.process(caller));
        assertEquals("Metadata S3 upload stopped before completion", error.getMessage());
        assertFalse(caller.isRouteStop());
    }

    @Test
    void stoppedIdentifierMarshallingDoesNotLeaveCallerRunning() {
        var processor = new IdentifierOutputContent();
        ReflectionTestUtils.setField(processor, "outputMarshall", stoppedProducer());
        Exchange caller = ExchangeBuilder.anExchange(context).withBody(List.of()).build();

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> processor.process(caller));
        assertEquals("Identifier output marshalling stopped before completion", error.getMessage());
        assertFalse(caller.isRouteStop());
    }

    @Test
    void stoppedIdentifierUploadDoesNotLeaveCallerRunning() {
        var processor = new IdentifierOutputContent();
        var marshaller = mock(ProducerTemplate.class);
        when(marshaller.send(any(Exchange.class))).thenAnswer(invocation -> {
            Exchange response = invocation.getArgument(0);
            response.getMessage().setBody(new InputStreamCache("output".getBytes(StandardCharsets.ISO_8859_1)));
            return response;
        });
        ReflectionTestUtils.setField(processor, "outputMarshall", marshaller);
        ReflectionTestUtils.setField(processor, "s3Upload", stoppedProducer());
        var wrapper = new IdentifierContentWrapper();
        wrapper.setPscdDataExport(new PscdDataExport());
        var identifier = new EfileIdentifier();
        identifier.setOutputFileName("output.txt");
        wrapper.setEfileIdentifier(identifier);
        Exchange caller = ExchangeBuilder.anExchange(context).withBody(List.of(wrapper)).build();

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> processor.process(caller));
        assertEquals("Identifier output S3 upload stopped before completion", error.getMessage());
        assertFalse(caller.isRouteStop());
    }

    private ProducerTemplate stoppedProducer() {
        var producer = mock(ProducerTemplate.class);
        when(producer.send(any(Exchange.class))).thenAnswer(invocation -> {
            Exchange response = invocation.getArgument(0);
            response.setRouteStop(true);
            return response;
        });
        return producer;
    }
}
