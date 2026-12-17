package dev.dashaun.e2e;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runtime-agnostic end-to-end HTTP contract tests for the Hello API.
 *
 * When -Dapp.baseUrl (or APP_BASE_URL) is set, tests run against that external URL.
 * Otherwise, Testcontainers automatically boots the packaged artifact from target/:
 * - Before migration (*-mule-application.jar): runs Mule Kernel 4.9.0 in Docker
 * - After migration (Spring Boot executable JAR): runs java -jar in Docker
 */
class HelloApiIT {

    private static final int APP_PORT = 8081;
    private static final String MULE_VERSION = "4.9.0";
    private static final String MULE_KERNEL_URL =
            "https://repository.mulesoft.org/releases/org/mule/distributions/mule-standalone/"
                    + MULE_VERSION + "/mule-standalone-" + MULE_VERSION + ".tar.gz";

    private static final Pattern JSON_MESSAGE_FIELD =
            Pattern.compile("^\\{\\s*\"message\"\\s*:\\s*\"([^\"]+)\"\\s*}$");

    private static GenericContainer<?> container;
    private static HttpClient httpClient;
    private static String baseUrl;

    @BeforeAll
    static void setUp() throws IOException {
        httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        String externalUrl = System.getProperty("app.baseUrl");
        if (externalUrl == null || externalUrl.isBlank()) {
            externalUrl = System.getenv("APP_BASE_URL");
        }
        if (externalUrl != null && !externalUrl.isBlank()) {
            baseUrl = externalUrl.endsWith("/") ? externalUrl.substring(0, externalUrl.length() - 1) : externalUrl;
            return;
        }

        Path artifact = findPackagedArtifact();
        if (artifact.getFileName().toString().endsWith("-mule-application.jar")) {
            container = startMuleKernelContainer(artifact);
        } else {
            container = startSpringBootContainer(artifact);
        }
        container.start();
        baseUrl = "http://" + container.getHost() + ":" + container.getMappedPort(APP_PORT);
    }

    @AfterAll
    static void tearDown() {
        if (container != null) {
            container.stop();
        }
    }

    private static Path findPackagedArtifact() throws IOException {
        Path targetDir = Path.of("target");
        if (!Files.isDirectory(targetDir)) {
            throw new IllegalStateException("target/ directory not found; run './mvnw package' before E2E tests.");
        }
        List<Path> jars;
        try (Stream<Path> stream = Files.list(targetDir)) {
            jars = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .filter(p -> !p.getFileName().toString().endsWith("-sources.jar"))
                    .filter(p -> !p.getFileName().toString().endsWith("-javadoc.jar"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        }
        return jars.stream()
                .filter(p -> p.getFileName().toString().endsWith("-mule-application.jar"))
                .findFirst()
                .orElseGet(() -> jars.stream()
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException(
                                "No packaged .jar found in target/; run './mvnw package' first.")));
    }

    private static GenericContainer<?> startMuleKernelContainer(Path muleAppJar) {
        ImageFromDockerfile muleImage = new ImageFromDockerfile("mule-kernel:" + MULE_VERSION, false)
                .withDockerfileFromBuilder(builder -> builder
                        .from("eclipse-temurin:17-jdk")
                        .env("MULE_HOME", "/opt/mule")
                        .env("MULE_BASE", "/opt/mule")
                        .run("curl -fsSL " + MULE_KERNEL_URL + " -o /tmp/mule.tar.gz"
                                + " && mkdir -p /opt/mule"
                                + " && tar -xzf /tmp/mule.tar.gz --strip-components=1 -C /opt/mule"
                                + " && rm -f /tmp/mule.tar.gz")
                        .workDir("/opt/mule")
                        .expose(APP_PORT)
                        .cmd(
                                "java",
                                "-Dmule.home=/opt/mule",
                                "-Dmule.base=/opt/mule",
                                "-Dmule.bootstrap.container.wrapper.class=org.mule.runtime.module.boot.tanuki.internal.MuleContainerTanukiWrapper",
                                "-Djava.net.preferIPv4Stack=TRUE",
                                "-Dorg.quartz.scheduler.skipUpdateCheck=true",
                                "-Dlog4j2.disable.jmx=true",
                                "-Dpolyglot.engine.WarnInterpreterOnly=false",
                                "-Djava.locale.providers=COMPAT,CLDR,SPI",
                                "--module-path", "/opt/mule/lib/boot:/opt/mule/lib/boot/tanuki",
                                "--add-modules", "java.se,org.mule.boot.tanuki,org.mule.runtime.jpms.utils,com.fasterxml.jackson.core",
                                "--add-opens", "java.base/java.lang=org.mule.runtime.jpms.utils",
                                "--add-opens", "java.base/java.lang.reflect=org.mule.runtime.jpms.utils",
                                "--add-opens", "java.base/java.lang.invoke=org.mule.runtime.jpms.utils",
                                "--add-opens", "java.sql/java.sql=org.mule.runtime.jpms.utils",
                                "--module", "org.mule.boot/org.mule.runtime.module.reboot.MuleContainerBootstrap"
                        )
                        .build());

        return new GenericContainer<>(muleImage)
                .withExposedPorts(APP_PORT)
                .withCopyFileToContainer(
                        MountableFile.forHostPath(muleAppJar),
                        "/opt/mule/apps/" + muleAppJar.getFileName())
                .waitingFor(Wait.forHttp("/hello")
                        .forPort(APP_PORT)
                        .forStatusCode(200)
                        .withStartupTimeout(Duration.ofMinutes(2)));
    }

    private static GenericContainer<?> startSpringBootContainer(Path springBootJar) {
        return new GenericContainer<>(DockerImageName.parse("eclipse-temurin:17-jdk"))
                .withExposedPorts(APP_PORT)
                .withCopyFileToContainer(MountableFile.forHostPath(springBootJar), "/app/app.jar")
                .withCommand("java", "-jar", "/app/app.jar")
                .waitingFor(Wait.forHttp("/hello")
                        .forPort(APP_PORT)
                        .forStatusCode(200)
                        .withStartupTimeout(Duration.ofSeconds(60)));
    }

    @Test
    void getHelloReturns200WithJsonContentType() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/hello"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode(), "Expected HTTP 200 from GET " + baseUrl + "/hello");
        String contentType = response.headers().firstValue("Content-Type").orElse("");
        assertTrue(contentType.toLowerCase().startsWith("application/json"),
                "Expected application/json Content-Type, but got: " + contentType);
    }

    @Test
    void getHelloReturnsExpectedGreetingPayload() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/hello"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        String body = response.body().trim();
        Matcher matcher = JSON_MESSAGE_FIELD.matcher(body);
        assertTrue(matcher.matches(), "Expected JSON object with single 'message' field, but got: " + body);
        assertEquals("Hello from MuleSoft!", matcher.group(1));
    }

    @Test
    void postHelloIsRejectedWithMethodNotAllowed() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/hello"))
                .timeout(Duration.ofSeconds(5))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(405, response.statusCode(),
                "Expected HTTP 405 Method Not Allowed for POST " + baseUrl + "/hello");
    }
}
