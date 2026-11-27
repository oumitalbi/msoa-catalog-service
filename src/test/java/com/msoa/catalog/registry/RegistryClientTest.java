package com.msoa.catalog.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class RegistryClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void postsExpectedRegistrationToGateway() throws IOException {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/registry/register", exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"message\":\"Service registered successfully\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();

        try {
            RegistryClient client = new RegistryClient(
                    objectMapper,
                    true,
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    "products-service",
                    "http://127.0.0.1:8082",
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                    Duration.ZERO);

            client.registerWithRetries();

            assertThat(method.get()).isEqualTo("POST");
            assertThat(path.get()).isEqualTo("/registry/register");
            assertThat(contentType.get()).startsWith("application/json");
            assertThat(objectMapper.readTree(requestBody.get()).properties())
                    .extracting(entry -> entry.getKey())
                    .containsExactlyInAnyOrder("name", "address");
            assertThat(objectMapper.readTree(requestBody.get()).get("name").asText())
                    .isEqualTo("products-service");
            assertThat(objectMapper.readTree(requestBody.get()).get("address").asText())
                    .isEqualTo("http://127.0.0.1:8082");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void unavailableGatewayDoesNotThrow() throws IOException {
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }
        RegistryClient client = new RegistryClient(
                objectMapper,
                true,
                "http://127.0.0.1:" + unusedPort,
                "products-service",
                "http://127.0.0.1:8082",
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(200)).build(),
                Duration.ZERO);

        assertThatCode(client::registerWithRetries).doesNotThrowAnyException();
    }
}
