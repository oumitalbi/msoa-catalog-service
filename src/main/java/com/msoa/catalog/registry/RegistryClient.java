package com.msoa.catalog.registry;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class RegistryClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(RegistryClient.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration RETRY_DELAY = Duration.ofSeconds(3);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(2);
    private static final String REGISTRATION_PATH = "/registry/register";

    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final String gatewayUrl;
    private final String serviceName;
    private final String serviceAddress;
    private final HttpClient httpClient;
    private final Duration retryDelay;

    @Autowired
    public RegistryClient(
            ObjectMapper objectMapper,
            @Value("${catalog.registry.enabled}") boolean enabled,
            @Value("${catalog.registry.gateway-url}") String gatewayUrl,
            @Value("${catalog.registry.service-name}") String serviceName,
            @Value("${catalog.registry.service-address}") String serviceAddress) {
        this(
                objectMapper,
                enabled,
                gatewayUrl,
                serviceName,
                serviceAddress,
                HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build(),
                RETRY_DELAY);
    }

    RegistryClient(
            ObjectMapper objectMapper,
            boolean enabled,
            String gatewayUrl,
            String serviceName,
            String serviceAddress,
            HttpClient httpClient,
            Duration retryDelay) {
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.gatewayUrl = gatewayUrl;
        this.serviceName = serviceName;
        this.serviceAddress = serviceAddress;
        this.httpClient = httpClient;
        this.retryDelay = retryDelay;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!enabled) {
            return;
        }

        Thread registrationThread = new Thread(this::registerWithRetries, "catalog-registry-registration");
        registrationThread.setDaemon(true);
        registrationThread.start();
    }

    void registerWithRetries() {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                registerOnce();
                LOGGER.info("Registered {} at {} on {}", serviceName, serviceAddress, gatewayUrl);
                return;
            } catch (IOException | InterruptedException | IllegalArgumentException exception) {
                LOGGER.warn(
                        "Registry registration attempt {}/{} failed for {} at {} on {}",
                        attempt,
                        MAX_ATTEMPTS,
                        serviceName,
                        serviceAddress,
                        gatewayUrl,
                        exception);
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (attempt == MAX_ATTEMPTS) {
                    LOGGER.warn("Registry registration abandoned after {} attempts", MAX_ATTEMPTS);
                    return;
                }
                try {
                    Thread.sleep(retryDelay.toMillis());
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    LOGGER.warn("Registry registration retries interrupted");
                    return;
                }
            }
        }
    }

    private void registerOnce() throws IOException, InterruptedException {
        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(new RegistrationRequest(serviceName, serviceAddress));
        } catch (JsonProcessingException exception) {
            throw new IOException("Unable to serialize registry request", exception);
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(gatewayUrl + REGISTRATION_PATH))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Registry returned HTTP " + response.statusCode());
        }
    }

    private record RegistrationRequest(String name, String address) {}
}
