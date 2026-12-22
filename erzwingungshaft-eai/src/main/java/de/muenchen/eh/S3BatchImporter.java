package de.muenchen.eh;

import de.muenchen.eh.infrastructure.common.ExchangeResult;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.ExchangeBuilder;
import org.apache.camel.component.aws2.s3.AWS2S3Configuration;
import org.apache.camel.component.aws2.s3.AWS2S3Constants;
import org.apache.camel.component.aws2.s3.AWS2S3Endpoint;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

/** Processes a snapshot of an S3 input synchronously, independent of poll timing. */
@Slf4j
@Component
public class S3BatchImporter {

    private final CamelContext camelContext;

    public S3BatchImporter(CamelContext camelContext) {
        this.camelContext = camelContext;
    }

    public Result importObjects(String endpointUri, String route, ProducerTemplate producer) throws Exception {
        AWS2S3Endpoint endpoint = camelContext.getEndpoint(endpointUri, AWS2S3Endpoint.class);
        endpoint.start();
        return importObjects(endpoint, route, producer);
    }

    Result importObjects(AWS2S3Endpoint endpoint, String route, ProducerTemplate producer) {
        AWS2S3Configuration config = endpoint.getConfiguration();
        S3Client client = endpoint.getS3Client();
        if (config.isIgnoreBody()) {
            throw new IllegalArgumentException("Batch input must include the S3 object body");
        }

        List<String> keys = listKeys(client, config);
        int completed = 0;
        List<String> failedKeys = new ArrayList<>();
        int skipped = 0;
        for (String key : keys) {
            try {
                GetObjectRequest.Builder request = GetObjectRequest.builder().bucket(config.getBucketName()).key(key);
                if (config.isUseCustomerKey()) {
                    request.sseCustomerKey(config.getCustomerKeyId())
                            .sseCustomerKeyMD5(config.getCustomerKeyMD5())
                            .sseCustomerAlgorithm(config.getCustomerAlgorithm());
                }
                ResponseBytes<GetObjectResponse> object = client.getObjectAsBytes(request.build());
                GetObjectResponse response = object.response();
                if (!config.isIncludeFolders() && response.contentType() != null
                        && response.contentType().toLowerCase(java.util.Locale.ROOT).startsWith("application/x-directory")) {
                    skipped++;
                    continue;
                }

                Exchange exchange = ExchangeBuilder.anExchange(camelContext)
                        .withBody(object.asByteArray())
                        .withHeader(AWS2S3Constants.KEY, key)
                        .withHeader(AWS2S3Constants.BUCKET_NAME, config.getBucketName())
                        .withHeader(AWS2S3Constants.CONTENT_TYPE, response.contentType())
                        .withHeader(AWS2S3Constants.CONTENT_LENGTH, response.contentLength())
                        .withHeader(AWS2S3Constants.LAST_MODIFIED, response.lastModified())
                        .withHeader(AWS2S3Constants.E_TAG, response.eTag())
                        .withHeader(AWS2S3Constants.VERSION_ID, response.versionId())
                        .withProperty(AWS2S3Constants.KEY, key)
                        .build();
                Exchange result = producer.send(route, exchange);
                ExchangeResult.throwIfFailed(result);

                // Use the original key, not the header changed by the backup producer.
                commit(client, config, key);
                completed++;
            } catch (Exception e) {
                failedKeys.add(key);
                log.error("Batch import failed for S3 object {}/{}", config.getBucketName(), key, e);
            }
        }
        return new Result(keys.size(), completed, List.copyOf(failedKeys), skipped);
    }

    /**
     * Lists all keys for the current input phase before processing any of them.
     *
     * <p>
     * The client comes from the configured Camel S3 endpoint, so its credentials and endpoint
     * settings are reused. Direct use of {@code listObjectsV2} gives this batch explicit access to
     * continuation tokens and truncation status. In Camel 4.14, the S3 producer's
     * {@code listObjects} operation returns the contents of one page without that pagination
     * metadata. A Camel route would therefore need additional pagination handling to reliably
     * determine when all input objects have been listed.
     * </p>
     *
     * <p>
     * The resulting list is not an atomic S3 snapshot; input objects must remain stable while
     * the listing is collected.
     * </p>
     *
     * @param client the S3 client supplied by the Camel endpoint
     * @param config the endpoint configuration, including bucket, prefix and optional file names
     * @return the keys selected for this input phase
     */
    private List<String> listKeys(S3Client client, AWS2S3Configuration config) {
        String bucket = config.getBucketName();
        if (config.getDoneFileName() != null && !exists(client, bucket, config.getDoneFileName())) {
            return List.of();
        }
        if (config.getFileName() != null) {
            return exists(client, bucket, config.getFileName()) ? List.of(config.getFileName()) : List.of();
        }

        List<String> keys = new ArrayList<>();
        String token = null;
        do {
            String previousToken = token;
            ListObjectsV2Request request = ListObjectsV2Request.builder().bucket(bucket)
                    .prefix(config.getPrefix()).delimiter(config.getDelimiter()).continuationToken(token).build();
            ListObjectsV2Response response = client.listObjectsV2(request);
            response.contents().stream().map(S3Object::key).forEach(keys::add);
            token = Boolean.TRUE.equals(response.isTruncated()) ? response.nextContinuationToken() : null;
            if (Boolean.TRUE.equals(response.isTruncated()) && (token == null || token.equals(previousToken))) {
                throw new IllegalStateException("S3 returned an invalid continuation token for " + bucket);
            }
        } while (token != null);
        return keys;
    }

    private boolean exists(S3Client client, String bucket, String key) {
        try {
            client.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
            return true;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            throw e;
        }
    }

    private void commit(S3Client client, AWS2S3Configuration config, String key) {
        if (config.isMoveAfterRead()) {
            String destinationKey = (config.getDestinationBucketPrefix() == null ? "" : config.getDestinationBucketPrefix())
                    + key + (config.getDestinationBucketSuffix() == null ? "" : config.getDestinationBucketSuffix());
            if (config.isRemovePrefixOnMove() && config.getPrefix() != null) {
                destinationKey = destinationKey.replaceFirst(config.getPrefix(), "");
            }
            client.copyObject(CopyObjectRequest.builder().sourceBucket(config.getBucketName()).sourceKey(key)
                    .destinationBucket(config.getDestinationBucket()).destinationKey(destinationKey).build());
        }
        if (config.isDeleteAfterRead()) {
            client.deleteObject(DeleteObjectRequest.builder().bucket(config.getBucketName()).key(key).build());
        }
    }

    public record Result(int found, int completed, List<String> failedKeys, int skipped) {
        public int failed() {
            return failedKeys.size();
        }
    }
}
