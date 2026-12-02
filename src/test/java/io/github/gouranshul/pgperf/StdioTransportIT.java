package io.github.gouranshul.pgperf;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.gouranshul.pgperf.support.DemoDatabase;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Starts the packaged jar the way an MCP client does over stdio: as a child process speaking
 * JSON-RPC on stdin/stdout. Runs after {@code package}, so it tests the real artifact.
 */
@Testcontainers(disabledWithoutDocker = true)
class StdioTransportIT {

    private static Path jar;

    @BeforeAll
    static void findJar() {
        jar = Path.of(System.getProperty("pgperf.jar", "target/pg-perf-mcp.jar"));
        assertThat(jar).as("packaged jar (set by failsafe)").exists();
    }

    /** Arguments shared by every test: stdio profile, the demo database, and no API key at all. */
    private static List<String> serverArgs() {
        return List.of("-jar", jar.toString(),
                "--spring.profiles.active=stdio",
                "--spring.datasource.url=" + DemoDatabase.get().getJdbcUrl(),
                "--spring.datasource.username=" + DemoDatabase.READONLY_USER,
                "--spring.datasource.password=" + DemoDatabase.READONLY_PASSWORD,
                "--pgperf.security.api-key=");
    }

    private static String java() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    @Test
    void listsEveryToolAndCallsOneWithoutAnApiKey() {
        ServerParameters parameters = ServerParameters.builder(java()).args(serverArgs()).build();
        StdioClientTransport transport = new StdioClientTransport(parameters, McpJsonDefaults.getMapper());
        McpSyncClient client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(60)).build();
        try {
            client.initialize();

            assertThat(client.listTools().tools()).extracting(Tool::name).containsExactlyInAnyOrder(
                    "top_slow_queries", "explain_query", "suggest_indexes", "unused_indexes", "table_health",
                    "blocking_sessions", "slow_functions", "explain_function");

            CallToolResult result = client.callTool(new CallToolRequest("table_health", Map.of("table", "shop.orders")));
            assertThat(result.isError()).isFalse();
        } finally {
            client.closeGracefully();
        }
    }

    @Test
    void stdoutCarriesNothingButProtocolMessages() throws Exception {
        List<String> command = new ArrayList<>();
        command.add(java());
        command.addAll(serverArgs());
        Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        List<String> stdout = new ArrayList<>();
        try (OutputStream stdin = process.getOutputStream();
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            send(stdin, """
                    {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",\
                    "capabilities":{},"clientInfo":{"name":"stdout-check","version":"1"}}}""");
            String line;
            // Everything up to the initialize response, including any startup output, is checked.
            while ((line = reader.readLine()) != null) {
                stdout.add(line);
                if (line.contains("\"id\":1")) {
                    break;
                }
            }
            send(stdin, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            send(stdin, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}");
            while ((line = reader.readLine()) != null) {
                stdout.add(line);
                if (line.contains("\"id\":2")) {
                    break;
                }
            }
        } finally {
            process.destroy();
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        }

        assertThat(stdout).hasSizeGreaterThanOrEqualTo(2)
                .allSatisfy(line -> assertThat(line).startsWith("{\"jsonrpc\":\"2.0\""));
        assertThat(stdout.getLast()).contains("\"top_slow_queries\"");
    }

    private static void send(OutputStream stdin, String message) throws IOException {
        stdin.write((message + "\n").getBytes(StandardCharsets.UTF_8));
        stdin.flush();
    }
}
