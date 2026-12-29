/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.testing.support;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

public abstract class SelfServiceIntegrationTestBase {

  /**
   * Tenant HMAC secret the step-up integration test writes into the tenant settings (test value
   * only).
   */
  protected static final String STEP_UP_HMAC_SECRET = "it-stepup-hmac-secret-it-stepup-hmac-1234";

  private static final Logger LOG = LoggerFactory.getLogger(SelfServiceIntegrationTestBase.class);

  private static final AtomicInteger PRODUCT_COUNTER = new AtomicInteger();

  private static final Network network = Network.newNetwork();

  protected static final PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:15-alpine")
          .withNetwork(network)
          .withNetworkAliases("db")
          .withDatabaseName("fineract_default")
          .withUsername("postgres")
          .withPassword("postgres");

  protected static final GenericContainer<?> fineract;

  static {
    postgres.start();

    try {
      postgres.execInContainer("psql", "-U", "postgres", "-c", "CREATE DATABASE fineract_tenants;");
    } catch (Exception e) {
      throw new RuntimeException(
          "Failed to initialize fineract_tenants database in Testcontainers", e);
    }

    final String fromEnv = System.getenv("FINERACT_IT_IMAGE");
    final String fromProperty = System.getProperty("fineract.it.image");
    final String defaultImage = "apache/fineract:develop";
    final String fineractImage =
        fromProperty != null && !fromProperty.isBlank()
            ? fromProperty
            : (fromEnv != null && !fromEnv.isBlank() ? fromEnv : defaultImage);
    final DockerImageName dockerImageName =
        DockerImageName.parse(fineractImage).asCompatibleSubstituteFor("apache/fineract");

    String buildDir = System.getProperty("project.build.directory", "target");
    String testPluginsPath = buildDir + "/test-plugins";
    java.io.File testPluginsDir = new java.io.File(testPluginsPath);
    if (!testPluginsDir.exists() && !testPluginsDir.mkdirs()) {
      throw new IllegalStateException(
          "Failed to create test-plugins directory at: " + testPluginsPath);
    }
    if (!testPluginsDir.isDirectory()) {
      throw new IllegalStateException("Path exists but is not a directory: " + testPluginsPath);
    }

    fineract =
        new GenericContainer<>(dockerImageName)
            .withNetwork(network)
            .withExposedPorts(8443)
            .withEnv("FINERACT_HIKARI_JDBC_URL", "jdbc:postgresql://db:5432/fineract_tenants")
            .withEnv("FINERACT_HIKARI_USERNAME", "postgres")
            .withEnv("FINERACT_HIKARI_PASSWORD", "postgres")
            .withEnv("FINERACT_HIKARI_DRIVER_SOURCE_CLASS_NAME", "org.postgresql.Driver")
            .withEnv("FINERACT_DEFAULT_TENANTDB_HOSTNAME", "db")
            .withEnv("FINERACT_DEFAULT_TENANTDB_PORT", "5432")
            .withEnv("FINERACT_DEFAULT_TENANTDB_UID", "postgres")
            .withEnv("FINERACT_DEFAULT_TENANTDB_PWD", "postgres")
            .withEnv("FINERACT_DEFAULT_TENANTDB_CONN_PARAMS", "")
            .withEnv("FINERACT_MODULE_SELFSERVICE_ENABLED", "true")
            .withEnv("SPRING_MAIN_ALLOW_BEAN_DEFINITION_OVERRIDING", "true")
            .withEnv("FINERACT_MODULES_SELFSERVICE_RUNREPORTS_ALLOWLIST", "Client Details")
            // The transaction PIN needs its pepper from the environment (test value only).
            .withEnv(
                "SELFSERVICE_TRANSACTION_PIN_PEPPER_V1", "it-transaction-pin-pepper-0123456789ab")
            // Nightly in production; every few seconds here so a test can wait for it.
            .withEnv("MIFOS_SELF_SERVICE_TRANSACTION_PIN_PURGE_CRON", "*/5 * * * * *")
            .withEnv("TZ", "UTC")
            .withEnv("JAVA_TOOL_OPTIONS", "-Xmx2G")
            .withEnv("FINERACT_SERVER_SSL_ENABLED", "true")
            .withEnv("FINERACT_SERVER_PORT", "8443")
            .withCopyFileToContainer(
                MountableFile.forHostPath(findPluginJar(buildDir)),
                "/app/plugins/selfservice-plugin.jar")
            .withCopyFileToContainer(
                MountableFile.forHostPath(testPluginsPath + "/"), "/app/test-plugins/")
            .withCreateContainerCmdModifier(
                cmd -> {
                  cmd.withEntrypoint(
                      "sh",
                      "-c",
                      "CLASSPATH=$(cat /app/jib-classpath-file) && exec java $JAVA_TOOL_OPTIONS"
                          + " -Duser.home=/tmp -Dfile.encoding=UTF-8 -Duser.timezone=UTC"
                          + " -Djava.security.egd=file:/dev/./urandom -cp"
                          + " /app/plugins/selfservice-plugin.jar:/app/test-plugins/*:$CLASSPATH "
                          + "org.apache.fineract.ServerApplication");
                  cmd.withCmd();
                })
            .withLogConsumer(new Slf4jLogConsumer(LOG).withPrefix("fineract"))
            .waitingFor(
                Wait.forHttps("/fineract-provider/actuator/health")
                    .allowInsecure()
                    .forStatusCode(200)
                    .withStartupTimeout(Duration.ofMinutes(15)));

    try {
      fineract.start();
    } catch (Exception e) {
      String containerLogs = "";
      try {
        containerLogs = fineract.getLogs();
      } catch (Exception logEx) {
        containerLogs = "Failed to retrieve container logs: " + logEx.getMessage();
      }
      LOG.error(
          "Fineract container failed to start. Image: {}. Container logs:\n{}",
          fineract.getDockerImageName(),
          containerLogs);
      throw new ExceptionInInitializerError(e);
    }

    // Fail fast if the container exited during or right after startup.
    if (!fineract.isRunning()) {
      String containerLogs = "";
      try {
        containerLogs = fineract.getLogs();
      } catch (Exception logEx) {
        containerLogs = "Failed to retrieve container logs: " + logEx.getMessage();
      }
      if (containerLogs.contains("Application run failed")) {
        LOG.error(
            "Fineract container crashed during startup (Application run failed). Image: {}."
                + " Container logs:\n"
                + "{}",
            fineract.getDockerImageName(),
            containerLogs);
      } else {
        LOG.error(
            "Fineract container is not running after startup. Image: {}. Container logs:\n{}",
            fineract.getDockerImageName(),
            containerLogs);
      }
      throw new ExceptionInInitializerError(
          new IllegalStateException("Fineract container is not running after startup"));
    }
  }

  /**
   * Locates the plugin jar built by the {@code package} phase for the CURRENT build. The file name
   * carries the project version, which changes with every release, so it is not hard-coded. It
   * never falls back to another version: stale jars must not be tested by accident.
   */
  private static String findPluginJar(String buildDir) {
    final java.nio.file.Path dir = java.nio.file.Path.of(buildDir);
    try {
      final java.nio.file.Path pomProperties = dir.resolve("maven-archiver/pom.properties");
      return java.nio.file.Files.isRegularFile(pomProperties)
          ? jarNamedBy(pomProperties, dir)
          : onlyPluginJarIn(dir);
    } catch (java.io.IOException e) {
      throw new IllegalStateException("Cannot look for the plugin jar in " + buildDir, e);
    }
  }

  /** The jar that the package phase says it built; it must exist. */
  private static String jarNamedBy(java.nio.file.Path pomProperties, java.nio.file.Path dir)
      throws java.io.IOException {
    final java.util.Properties properties = new java.util.Properties();
    try (java.io.InputStream in = java.nio.file.Files.newInputStream(pomProperties)) {
      properties.load(in);
    }
    final java.nio.file.Path jar =
        dir.resolve(
            properties.getProperty("artifactId")
                + "-"
                + properties.getProperty("version")
                + ".jar");
    if (!java.nio.file.Files.isRegularFile(jar)) {
      throw new IllegalStateException(
          "The build metadata names "
              + jar
              + " but it does not exist. Run 'mvn clean package' first.");
    }
    return jar.toString();
  }

  /** Without build metadata exactly one candidate must exist. */
  private static String onlyPluginJarIn(java.nio.file.Path dir) throws java.io.IOException {
    try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(dir)) {
      final java.util.List<String> candidates =
          files
              .map(path -> path.getFileName().toString())
              .filter(
                  name ->
                      name.startsWith("selfservice-plugin-")
                          && name.endsWith(".jar")
                          && !name.endsWith("-sources.jar")
                          && !name.endsWith("-javadoc.jar")
                          && !name.endsWith("-tests.jar"))
              .toList();
      if (candidates.size() != 1) {
        throw new IllegalStateException(
            "Expected exactly one plugin jar in "
                + dir
                + " but found "
                + candidates
                + ". Run 'mvn clean package' first.");
      }
      return dir.resolve(candidates.get(0)).toString();
    }
  }

  protected static int getFineractPort() {
    return fineract.getMappedPort(8443);
  }

  /**
   * Executes a SQL statement inside the Postgres test container using {@code psql}. Uses {@code
   * ON_ERROR_STOP=1} so that any SQL error causes the execution to fail immediately, preventing
   * partial state corruption.
   */
  protected static void executeSqlInPostgres(String sql) {
    Container.ExecResult result =
        execPsql(
            """
            BEGIN;
            %s
            COMMIT;
            """
                .formatted(sql),
            false);
    if (result.getExitCode() != 0) {
      throw new RuntimeException("Failed to execute SQL in test database: " + result.getStderr());
    }
  }

  /**
   * Executes a SQL statement inside the Postgres test container after safely rendering parameters
   * as SQL literals for test-only usage.
   */
  protected static void executeSqlInPostgres(String sqlTemplate, Object... parameters) {
    String[] rendered = new String[parameters.length];
    for (int index = 0; index < parameters.length; index++) {
      rendered[index] = sqlLiteral(parameters[index]);
    }
    executeSqlInPostgres(sqlTemplate.formatted((Object[]) rendered));
  }

  /** Queries a single scalar value from the Postgres test container using {@code psql -tA}. */
  protected static String querySingleValueInPostgres(String sql) {
    Container.ExecResult result = execPsql(sql, true);
    if (result.getExitCode() != 0) {
      throw new RuntimeException("Failed to query test database: " + result.getStderr());
    }
    return result
        .getStdout()
        .lines()
        .map(String::trim)
        .filter(line -> !line.isEmpty())
        .findFirst()
        .orElse("");
  }

  /**
   * Wraps a Java string value as a SQL literal, escaping single quotes. Returns the string {@code
   * NULL} for null input.
   */
  protected static String sqlLiteral(String value) {
    if (value == null) {
      return "NULL";
    }
    return "'" + value.replace("'", "''") + "'";
  }

  /** Wraps a Java value as a SQL literal for test statements executed via {@code psql}. */
  protected static String sqlLiteral(Object value) {
    return sqlLiteral(value == null ? null : String.valueOf(value));
  }

  private static Container.ExecResult execPsql(String sql, boolean tuplesOnly) {
    List<String> command = new ArrayList<>();
    command.add("psql");
    command.add("-v");
    command.add("ON_ERROR_STOP=1");
    command.add("-U");
    command.add(postgres.getUsername());
    command.add("-d");
    command.add(postgres.getDatabaseName());
    if (tuplesOnly) {
      command.add("-t");
      command.add("-A");
    }
    command.add("-c");
    command.add(sql);
    try {
      return postgres.execInContainer(command.toArray(String[]::new));
    } catch (Exception e) {
      throw new RuntimeException("Failed to execute SQL in Postgres test container", e);
    }
  }

  /**
   * Fineract allows four characters for a savings product short name and requires it to be unique.
   * All integration test classes share one database, so a cut-off random value can collide.
   */
  protected static String nextProductShortName() {
    return String.format("%04d", PRODUCT_COUNTER.incrementAndGet());
  }

  /** Waits until a database backend matches {@code condition} on pg_stat_activity. */
  protected static void awaitBackend(String condition) throws InterruptedException {
    for (int attempt = 0; attempt < 50; attempt++) {
      if (!"0"
          .equals(
              querySingleValueInPostgres(
                  "SELECT COUNT(*) FROM pg_stat_activity WHERE " + condition))) {
        return;
      }
      TimeUnit.MILLISECONDS.sleep(100);
    }
    throw new IllegalStateException("no database backend reached " + condition);
  }
}
