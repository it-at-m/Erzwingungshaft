package de.muenchen.eh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.stream.IntStream;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.component.aws2.s3.AWS2S3Configuration;
import org.apache.camel.component.aws2.s3.AWS2S3Constants;
import org.apache.camel.component.aws2.s3.AWS2S3Endpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

class S3BatchImporterTest {

    @Test
    void processesAllPagesAndDeletesOriginalKeys() {
        var context = new DefaultCamelContext();
        var client = mock(S3Client.class);
        var producer = mock(ProducerTemplate.class);
        var endpoint = endpoint(client);
        endpoint.getConfiguration().setPrefix("input/");
        List<S3Object> first = objects(0, 1000);
        List<S3Object> second = objects(1000, 2000);
        when(client.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(ListObjectsV2Response.builder().contents(first).isTruncated(true).nextContinuationToken("next").build(),
                        ListObjectsV2Response.builder().contents(second).isTruncated(false).build());
        when(client.getObjectAsBytes(any(GetObjectRequest.class))).thenReturn(pdf());
        when(producer.send(eq("direct:pdf"), any(Exchange.class))).thenAnswer(invocation -> {
            Exchange exchange = invocation.getArgument(1);
            exchange.getMessage().setHeader(AWS2S3Constants.KEY, "backup/changed-key.pdf");
            return exchange;
        });

        S3BatchImporter.Result result = new S3BatchImporter(context).importObjects(endpoint, "direct:pdf", producer);

        assertEquals(new S3BatchImporter.Result(2000, 2000, List.of(), 0), result);
        ArgumentCaptor<ListObjectsV2Request> lists = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        verify(client, times(2)).listObjectsV2(lists.capture());
        assertEquals("input/", lists.getAllValues().getFirst().prefix());
        assertEquals("next", lists.getAllValues().getLast().continuationToken());
        ArgumentCaptor<DeleteObjectRequest> deletes = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(client, times(2000)).deleteObject(deletes.capture());
        assertEquals("input/0.pdf", deletes.getAllValues().getFirst().key());
        assertEquals("input/1999.pdf", deletes.getAllValues().getLast().key());
    }

    @Test
    void handledRouteFailureIsNotDeletedAndOtherObjectsContinue() {
        var context = new DefaultCamelContext();
        var client = mock(S3Client.class);
        var producer = mock(ProducerTemplate.class);
        when(client.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(ListObjectsV2Response.builder().contents(objects(0, 2)).isTruncated(false).build());
        when(client.getObjectAsBytes(any(GetObjectRequest.class))).thenReturn(pdf());
        when(producer.send(eq("direct:pdf"), any(Exchange.class))).thenAnswer(invocation -> {
            Exchange exchange = invocation.getArgument(1);
            if ("input/0.pdf".equals(exchange.getMessage().getHeader(AWS2S3Constants.KEY))) {
                exchange.setProperty(Exchange.EXCEPTION_CAUGHT, new IllegalStateException("failed"));
            } else {
                // An unassignable PDF deliberately stops its route without an exception.
                exchange.setRouteStop(true);
            }
            return exchange;
        });

        S3BatchImporter.Result result = new S3BatchImporter(context).importObjects(endpoint(client), "direct:pdf", producer);

        assertEquals(new S3BatchImporter.Result(2, 1, List.of("input/0.pdf"), 0), result);
        ArgumentCaptor<DeleteObjectRequest> deletes = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(client).deleteObject(deletes.capture());
        assertEquals("input/1.pdf", deletes.getValue().key());
        assertFalse(deletes.getValue().key().equals("input/0.pdf"));
    }

    private static AWS2S3Endpoint endpoint(S3Client client) {
        var endpoint = mock(AWS2S3Endpoint.class);
        var config = new AWS2S3Configuration();
        config.setBucketName("input-bucket");
        when(endpoint.getConfiguration()).thenReturn(config);
        when(endpoint.getS3Client()).thenReturn(client);
        return endpoint;
    }

    private static List<S3Object> objects(int from, int to) {
        return IntStream.range(from, to).mapToObj(i -> S3Object.builder().key("input/" + i + ".pdf").build()).toList();
    }

    private static ResponseBytes<GetObjectResponse> pdf() {
        return ResponseBytes.fromByteArray(GetObjectResponse.builder().contentType("application/pdf").contentLength(1L).build(), new byte[] { 1 });
    }
}
