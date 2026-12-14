package com.loop54.http;

import com.loop54.exceptions.EngineNotReachableException;
import com.loop54.Loop54Settings;
import com.loop54.Utils;
import com.loop54.VersionHeaders;
import com.loop54.exceptions.EngineStatusCodeException;
import com.loop54.exceptions.Loop54Exception;
import com.loop54.model.request.Request;
import com.loop54.model.response.ErrorResponse;
import com.loop54.model.response.Response;
import com.loop54.serialization.Serializer;
import com.loop54.user.UserMetaData;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.io.HttpClientResponseHandler;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Handles the request to the Loop54 API. This can be used as a singleton. */
public class RequestManager implements IRequestManager {
    private final CloseableHttpClient httpClient;

    private static class RequestData {
        final String action;
        final String body;
        final UserMetaData userMetaData;
        final String apiKey;

        private RequestData(final String action, final String body, final UserMetaData userMetaData, final String apiKey) {
            this.action = action;
            this.body = body;
            this.userMetaData = userMetaData;
            this.apiKey = apiKey;
        }
    }

    private final Loop54Settings settings;

    /**
     * @return Settings used by this request manager.
     */
    public Loop54Settings getSettings() {
        return settings;
    }

    /** @param settings The settings for this instance to use when calling Loop54. */
    public RequestManager(final Loop54Settings settings) {
        if (settings == null) {
			throw new IllegalArgumentException("Settings was null");
        }

        this.settings = settings;

		final var connectionConfig = ConnectionConfig
							.custom()
							.setConnectTimeout(Timeout.ofMilliseconds(settings.getRequestTimeoutMs()))
							.build();

		final var connectionManager = PoolingHttpClientConnectionManagerBuilder
							.create()
							.setDefaultConnectionConfig(connectionConfig)
							.build();

        final var requestConfig = RequestConfig
							.custom()
							.setConnectionRequestTimeout(Timeout.ofMilliseconds(settings.getRequestTimeoutMs()))
							.build();

		httpClient = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .setDefaultRequestConfig(requestConfig)
                .build();
    }

    @Override
    public <T extends Response> CompletableFuture<T> callEngineAsync(final String action, final Request requestData, final UserMetaData metaData, final Class<T> responseType) {
        if (action == null) {
			throw new IllegalArgumentException("Action was null");
        }

        if (requestData == null) {
			throw new IllegalArgumentException("Request data was null");
        }

        if (metaData == null) {
			throw new IllegalArgumentException("Metadata was null");
        }

        final CompletableFuture<T> future = new CompletableFuture<>();

        CompletableFuture.runAsync(() -> {
            try {
                final RequestData request = new RequestData(action, Serializer.serialize(requestData), metaData, settings.getApiKey());
                future.complete(makeHttpRequest(request, responseType));
            } catch (final Loop54Exception e) {
                future.completeExceptionally(e);
            }
        });

        return future;
    }

    private <T extends Response> T makeHttpRequest(final RequestData request, final Class<T> responseType) throws Loop54Exception {
        final String endpoint = getValidatedEndpoint();
        final HttpPost httpPost = new HttpPost(endpoint + "/" + request.action);
        setHeadersOnRequest(httpPost, request);
        httpPost.setEntity(new StringEntity(request.body, StandardCharsets.UTF_8));

        final HttpClientResponseHandler<ApiResponse> handler = response -> {
			final String content;
			final HttpEntity entity = response.getEntity();
            try {
				content = EntityUtils.toString(entity, StandardCharsets.UTF_8);
            } catch (final Exception e) {
                // Wrapped in its own type, so an error while reading the body stays distinguishable from connection errors
                throw new EntityReadException(e);
            }
            return new ApiResponse(response.getCode(), content);
        };

        final ApiResponse apiResponse;
        try {
            apiResponse = httpClient.execute(httpPost, handler);
        } catch (final EntityReadException e) {
            throw new EngineNotReachableException("Failed to receive a response from the engine at '" + endpoint + "'", e);
        } catch (final IOException e) {
            throw new EngineNotReachableException("Could not make request to engine at '" + endpoint + "', you might have entered the wrong endpoint or there might " +
                    "be a firewall blocking outgoing port 80", e);
        }

        if (apiResponse.statusCode / 100 == 2) {
			return Serializer.deserialize(apiResponse.content, responseType);
        } else {
			throw new EngineStatusCodeException(Serializer.deserialize(apiResponse.content, ErrorResponse.class).error);
        }
    }

    private String getValidatedEndpoint() {
        final String endpoint = Utils.fixEngineUrl(settings.getEndpoint());

        if (settings.getRequireHttps() && !Utils.urlIsHttps(endpoint)) {
			throw new IllegalArgumentException("If 'requireHttps' is true the endpoint needs to use the protocol 'https'");
        }

        return endpoint;
    }

    private void setHeadersOnRequest(final HttpPost httpPost, final RequestData request) {
        httpPost.setHeader(HttpHeaders.CONTENT_TYPE, "application/json");
        httpPost.addHeader(VersionHeaders.API_VERSION_HEADER, VersionHeaders.API_VERSION);
        httpPost.addHeader(VersionHeaders.LIB_VERSION_HEADER, VersionHeaders.LIB_VERSION);
        addHeaderIfNotNull(httpPost, Headers.API_KEY, settings.getApiKey());
        addHeaderIfNotNull(httpPost, Headers.USER_ID, request.userMetaData.getUserId());
        addHeaderIfNotNull(httpPost, Headers.IP_ADDRESS, request.userMetaData.getIpAddress());
        addHeaderIfNotNull(httpPost, Headers.USER_AGENT, request.userMetaData.getUserAgent());
        addHeaderIfNotNull(httpPost, Headers.REFERER, request.userMetaData.getReferer());
		final var userDevice = request.userMetaData.getUserDevice();
		if (userDevice != null) {
			httpPost.addHeader(Headers.USER_DEVICE, userDevice.name().toLowerCase(Locale.ROOT));
		}
    }

    private void addHeaderIfNotNull(final HttpPost httpPost, final String headerName, final String headerValue) {
        if (headerValue != null) {
			httpPost.addHeader(headerName, headerValue);
        }
    }

    /**
     * Closes the underlying HTTP client and releases any system resources associated with it.
     * After calling this method, the RequestManager should no longer be used.
     *
     * @throws IOException if an I/O error occurs while closing the HTTP client
     */
    @Override
    public void close() throws IOException {
        httpClient.close();
    }

    private record ApiResponse(int statusCode, String content){}

    private static final class EntityReadException extends IOException {
        EntityReadException(Exception cause) { super(cause); }
    }
}
