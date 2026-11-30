package dev.logcontext.monitor.integration;

import dev.logcontext.monitor.core.port.MonitoredApplicationRepository;
import dev.logcontext.monitor.application.target.TargetApplicationException;
import dev.logcontext.monitor.application.target.TargetErrorCode;
import dev.logcontext.monitor.integration.adapter.in.web.IntegratedApplicationsController;
import dev.logcontext.monitor.integration.application.IntegratedApplicationManagementService;
import dev.logcontext.monitor.integration.application.IntegrationApplicationRepository;
import dev.logcontext.monitor.integration.adapter.out.persistence.IntegratedApplicationEntity;
import dev.logcontext.monitor.integration.adapter.out.persistence.IntegratedInstanceEntity;
import dev.logcontext.monitor.integration.adapter.out.persistence.JpaIntegrationApplicationAdapter;
import dev.logcontext.monitor.integration.adapter.out.persistence.SpringDataIntegratedApplicationRepository;
import dev.logcontext.monitor.integration.adapter.out.persistence.SpringDataIntegratedInstanceRepository;
import dev.logcontext.monitor.integration.application.DefaultIntegrationService;
import dev.logcontext.monitor.integration.application.IntegrationProperties;
import dev.logcontext.monitor.integration.model.IntegratedApplication;
import dev.logcontext.protocol.HeartbeatRequest;
import dev.logcontext.protocol.RegistrationRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;

class IntegrationLeaseMigrationTest {
    private static final Instant START = Instant.parse("2026-01-01T12:00:00Z");
    private static final String TOKEN = "synthetic-integration-lease-test-token-long";
    private static final String AUTHORIZATION = "Bearer " + TOKEN;
    private static final String APPLICATION_KEY = "lease-test-api";
    private static final UUID INSTANCE_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final String ENDPOINT = "http://127.0.0.1:8123/log-context/v1";

    @TempDir
    Path temporaryDirectory;

    @Test
    void migratesV1V2FileDatabaseToV3PreservingArchivedSourcesAndRevisions() throws SQLException {
        String url = "jdbc:h2:file:" + temporaryDirectory.resolve("migration-monitor").toAbsolutePath()
                .toString().replace('\\', '/') + ";DB_CLOSE_ON_EXIT=FALSE";
        UUID applicationId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID sourceId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration").target("2")
                .load().migrate();
        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO monitored_application
                    (id,name,base_package,parser_id,enabled,created_at,updated_at,version,configuration_revision)
                    VALUES (?, 'Synthetic files app', 'com.example.files', 'java-spring', FALSE,
                            TIMESTAMP WITH TIME ZONE '2026-01-01 12:00:00+00:00',
                            TIMESTAMP WITH TIME ZONE '2026-01-01 12:00:01+00:00', 7, 11)
                    """)) {
                insert.setObject(1, applicationId);
                assertThat(insert.executeUpdate()).isEqualTo(1);
            }
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO log_source
                    (id,application_id,source_type,root_id,relative_path,initial_position,state,configured,revision)
                    VALUES (?, ?, 'FILE', 'synthetic-root', 'service.log', 'BEGINNING', 'WAITING_FILE', FALSE, 5)
                    """)) {
                insert.setObject(1, sourceId);
                insert.setObject(2, applicationId);
                assertThat(insert.executeUpdate()).isEqualTo(1);
            }
        }

        Flyway migration = Flyway.configure().dataSource(url, "sa", "")
                .locations("classpath:db/migration").target("3").load();
        assertThat(migration.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(migration.info().current().getVersion().getVersion()).isEqualTo("3");
        // Reopen the on-disk database, rather than relying on the connection that seeded V2.
        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            try (ResultSet row = statement.executeQuery("SELECT * FROM monitored_application")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getObject("id", UUID.class)).isEqualTo(applicationId);
                assertThat(row.getString("name")).isEqualTo("Synthetic files app");
                assertThat(row.getString("base_package")).isEqualTo("com.example.files");
                assertThat(row.getBoolean("enabled")).isFalse();
                assertThat(row.getLong("version")).isEqualTo(7);
                assertThat(row.getLong("configuration_revision")).isEqualTo(11);
                assertThat(row.next()).isFalse();
            }
            try (ResultSet row = statement.executeQuery("SELECT * FROM log_source")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getObject("id", UUID.class)).isEqualTo(sourceId);
                assertThat(row.getObject("application_id", UUID.class)).isEqualTo(applicationId);
                assertThat(row.getString("source_type")).isEqualTo("FILE");
                assertThat(row.getString("root_id")).isEqualTo("synthetic-root");
                assertThat(row.getString("relative_path")).isEqualTo("service.log");
                assertThat(row.getString("initial_position")).isEqualTo("BEGINNING");
                assertThat(row.getString("state")).isEqualTo("WAITING_FILE");
                assertThat(row.getBoolean("configured")).isFalse();
                assertThat(row.getLong("revision")).isEqualTo(5);
                assertThat(row.next()).isFalse();
            }
            assertThat(queryStrings(statement, "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA='PUBLIC'"))
                    .contains("MONITORED_APPLICATION", "LOG_SOURCE", "INTEGRATED_APPLICATION", "INTEGRATED_INSTANCE")
                    .noneMatch(name -> name.contains("EVENT") || name.contains("PAYLOAD"));
            assertThat(queryStrings(statement, """
                    SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS
                    WHERE TABLE_NAME IN ('INTEGRATED_APPLICATION', 'INTEGRATED_INSTANCE')
                    """))
                    .noneMatch(name -> name.contains("TOKEN") || name.contains("SECRET") || name.contains("CREDENTIAL")
                            || name.contains("MESSAGE") || name.contains("PAYLOAD") || name.contains("EVENT")
                            || name.contains("AUTHORIZATION"));
            assertThat(queryStrings(statement, """
                    SELECT CONSTRAINT_TYPE FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
                    WHERE TABLE_NAME='INTEGRATED_APPLICATION'
                    """))
                    .contains("PRIMARY KEY", "UNIQUE");
            assertThat(queryStrings(statement, """
                    SELECT CONSTRAINT_TYPE FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
                    WHERE TABLE_NAME='INTEGRATED_INSTANCE'
                    """))
                    .contains("PRIMARY KEY", "FOREIGN KEY");
            assertThat(queryStrings(statement, """
                    SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.INDEX_COLUMNS
                    WHERE TABLE_NAME='INTEGRATED_INSTANCE' AND INDEX_NAME='IX_INTEGRATED_INSTANCE_LEASE'
                    """))
                    .containsExactly("LAST_RECEIVED_AT");
        }
        assertThat(migration.migrate().migrationsExecuted).isZero();
    }

    @Test
    void leaseExpiresAtExactlyThirtySecondsUsingMonitorReceiptNotBootTime() {
        Fixture fixture = new Fixture();
        fixture.adapter.register(registration(), START, START);
        assertPresence(fixture.adapter.findAll(START).getFirst(), true, "CONNECTED");
        fixture.clock.set(START.plusSeconds(30).minusNanos(1));
        assertPresence(fixture.adapter.findAll(START).getFirst(), true, "CONNECTED");
        fixture.clock.set(START.plusSeconds(30));
        assertPresence(fixture.adapter.findAll(START).getFirst(), false, "OFFLINE");
        fixture.clock.set(START.plusSeconds(31));
        assertPresence(fixture.adapter.findAll(START).getFirst(), false, "OFFLINE");
    }

    @Test
    void monitorRestartRequiresFreshHeartbeatEvenWhenPersistedLeaseIsStillYoung() {
        Fixture fixture = new Fixture();
        DefaultIntegrationService beforeRestart = fixture.service();
        beforeRestart.register(registration(), AUTHORIZATION);
        assertPresence(beforeRestart.listApplications().getFirst(), true, "CONNECTED");
        fixture.clock.set(START.plusSeconds(5));
        DefaultIntegrationService afterRestart = fixture.service();
        assertPresence(afterRestart.listApplications().getFirst(), false, "OFFLINE");
        fixture.clock.set(START.plusSeconds(6));
        afterRestart.heartbeat(heartbeat(), AUTHORIZATION);
        IntegratedApplication fresh = afterRestart.listApplications().getFirst();
        assertPresence(fresh, true, "CONNECTED");
        assertThat(fresh.instances().getFirst().lastReceivedAt()).isEqualTo(START.plusSeconds(6));
        fixture.clock.set(START.plusSeconds(36));
        assertPresence(afterRestart.listApplications().getFirst(), false, "OFFLINE");
    }

    @Test
    void heartbeatAndRepeatedRegistrationDoNotOverwriteEditedMetadataOrReenableApplication() {
        Fixture fixture = new Fixture();
        DefaultIntegrationService service = fixture.service();
        var registrationResponse = service.register(registration(), AUTHORIZATION);
        assertThat(registrationResponse.applicationId()).isEqualTo(UUID.nameUUIDFromBytes(
                ("logcontext:application:" + APPLICATION_KEY).getBytes(StandardCharsets.UTF_8)));
        IntegratedApplicationEntity entity = fixture.applications.get(APPLICATION_KEY);
        Instant editedAt = START.plusSeconds(1);
        entity.edit("Operator edited name", "com.example.operator", editedAt);
        entity.enabled(false, editedAt);
        fixture.clock.set(START.plusSeconds(10));
        service.heartbeat(heartbeat(), AUTHORIZATION);
        fixture.clock.set(START.plusSeconds(11));
        // Null basePackage in registration must not erase the explicit operator value.
        service.register(new RegistrationRequest(1, APPLICATION_KEY, INSTANCE_ID, "Ignored registration name", null,
                registration().bootTime(), ENDPOINT, "1", List.of("events")), AUTHORIZATION);
        IntegratedApplication application = service.listApplications().getFirst();
        assertThat(application.name()).isEqualTo("Operator edited name");
        assertThat(application.basePackage()).isEqualTo("com.example.operator");
        assertThat(application.enabled()).isFalse();
        assertThat(application.updatedAt()).isEqualTo(editedAt);
        assertThat(application.connectionState()).isEqualTo("DISABLED");
        assertThat(application.instances()).hasSize(1);
        assertThat(application.instances().getFirst().connectionState()).isEqualTo("DISABLED");
        assertThat(fixture.applications).hasSize(1);
        assertThat(fixture.instances).hasSize(1);
    }

    private static List<String> queryStrings(Statement statement, String query) throws SQLException {
        List<String> values = new ArrayList<>();
        try (ResultSet rows = statement.executeQuery(query)) {
            while (rows.next()) values.add(rows.getString(1));
        }
        return values;
    }

    @Test
    void managementUsesDomainPortAndChecksExpectedVersionAgainInAdapter() {
        Fixture fixture = new Fixture();
        fixture.service().register(registration(), AUTHORIZATION);
        IntegratedApplicationManagementService management = fixture.management();
        UUID id = fixture.applications.get(APPLICATION_KEY).getId();
        fixture.applications.get(APPLICATION_KEY).enabled(false, START);
        fixture.clock.set(START.plusSeconds(2));
        management.edit(id, "Updated through use case", "com.example.updated", 0);
        IntegratedApplication updated = management.find(id);
        assertThat(updated.name()).isEqualTo("Updated through use case");
        assertThat(updated.basePackage()).isEqualTo("com.example.updated");
        assertThat(updated.updatedAt()).isEqualTo(START.plusSeconds(2));
        assertThat(updated.instances()).hasSize(1);
        assertThat(updated.instances().getFirst().lastReceivedAt()).isEqualTo(START);
        assertThatThrownBy(() -> management.edit(id, "Stale", "com.example.stale", 5))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        failure -> assertThat(failure.code()).isEqualTo(TargetErrorCode.VERSION_CONFLICT));
        assertThatThrownBy(() -> fixture.adapter.edit(id, "Stale", "com.example.stale", 5, START))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        failure -> assertThat(failure.code()).isEqualTo(TargetErrorCode.VERSION_CONFLICT));
        assertThat(management.find(id).name()).isEqualTo("Updated through use case");
    }

    @Test
    void managementEnablingHonorsCombinedFilesAndStarterLimitAndIdempotentNoop() {
        Fixture fixture = new Fixture();
        fixture.service().register(registration(), AUTHORIZATION);
        IntegratedApplicationManagementService management = fixture.management();
        IntegratedApplicationEntity entity = fixture.applications.get(APPLICATION_KEY);
        entity.enabled(false, START);
        when(fixture.files.countEnabled()).thenReturn(10L);
        assertThatThrownBy(() -> management.setEnabled(entity.getId(), true, 0))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        failure -> assertThat(failure.code()).isEqualTo(TargetErrorCode.ENABLED_LIMIT_REACHED));
        assertThat(entity.isEnabled()).isFalse();
        when(fixture.files.countEnabled()).thenReturn(9L);
        fixture.clock.set(START.plusSeconds(3));
        management.setEnabled(entity.getId(), true, 0);
        assertThat(entity.isEnabled()).isTrue();
        assertThat(entity.getUpdatedAt()).isEqualTo(START.plusSeconds(3));
        fixture.clock.set(START.plusSeconds(4));
        management.setEnabled(entity.getId(), true, 0);
        assertThat(entity.getUpdatedAt()).isEqualTo(START.plusSeconds(3));
    }

    @Test
    void managementTranslatesFlushOptimisticConflictAndValidatesWithoutWriting() {
        IntegrationApplicationRepository repository = mock(IntegrationApplicationRepository.class);
        MonitoredApplicationRepository files = mock(MonitoredApplicationRepository.class);
        Clock clock = Clock.fixed(START, ZoneOffset.UTC);
        UUID id = UUID.randomUUID();
        IntegratedApplication application = new IntegratedApplication(id, APPLICATION_KEY, "Synthetic app",
                "com.example.lease", "java-spring", false, 7, START, START, List.of(), "WAITING");
        when(repository.findById(id, START)).thenReturn(Optional.of(application));
        IntegratedApplicationManagementService management = new IntegratedApplicationManagementService(repository, files, clock);
        assertThatThrownBy(() -> management.edit(id, "", "com.example.valid", 7))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        failure -> assertThat(failure.code()).isEqualTo(TargetErrorCode.INVALID_NAME));
        assertThatThrownBy(() -> management.edit(id, "Valid", "not a package", 7))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        failure -> assertThat(failure.code()).isEqualTo(TargetErrorCode.INVALID_BASE_PACKAGE));
        verify(repository, never()).edit(any(UUID.class), anyString(), anyString(), anyLong(), any(Instant.class));
        doThrow(new OptimisticLockingFailureException("synthetic persistence detail"))
                .when(repository).edit(id, "Valid", "com.example.valid", 7, START);
        assertThatThrownBy(() -> management.edit(id, "Valid", "com.example.valid", 7))
                .isInstanceOfSatisfying(TargetApplicationException.class, failure -> {
                    assertThat(failure.code()).isEqualTo(TargetErrorCode.VERSION_CONFLICT);
                    assertThat(failure.getMessage()).isEqualTo("VERSION_CONFLICT");
                    assertThat(failure.getCause()).isNull();
                });
        doThrow(new OptimisticLockingFailureException("synthetic persistence detail"))
                .when(repository).setEnabled(id, true, 7, START);
        assertThatThrownBy(() -> management.setEnabled(id, true, 7))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        failure -> assertThat(failure.code()).isEqualTo(TargetErrorCode.VERSION_CONFLICT));
        UUID missing = UUID.randomUUID();
        assertThatThrownBy(() -> management.find(missing))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        failure -> assertThat(failure.code()).isEqualTo(TargetErrorCode.APPLICATION_NOT_FOUND));
    }

    @Test
    void controllerValidatesFormsDelegatesAndReturnsSafeConflictOrMissingStatus() throws Exception {
        IntegratedApplicationManagementService management = mock(IntegratedApplicationManagementService.class);
        UUID id = UUID.randomUUID();
        when(management.find(id)).thenReturn(new IntegratedApplication(id, APPLICATION_KEY, "Synthetic app",
                "com.example.lease", "java-spring", true, 7, START, START, List.of(), "WAITING"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new IntegratedApplicationsController(management)).build();
        mvc.perform(get("/applications/integrated/" + id + "/edit"))
                .andExpect(status().isOk()).andExpect(model().attributeExists("integrationForm"));
        mvc.perform(post("/applications/integrated/" + id).param("name", "").param("basePackage", "invalid package")
                        .param("version", "7"))
                .andExpect(status().isOk()).andExpect(model().attributeHasFieldErrors("integrationForm", "name", "basePackage"));
        verify(management, never()).edit(any(UUID.class), anyString(), anyString(), anyLong());
        mvc.perform(post("/applications/integrated/" + id).param("name", "Valid").param("basePackage", "com.example.valid")
                        .param("version", "7"))
                .andExpect(status().is3xxRedirection());
        verify(management).edit(id, "Valid", "com.example.valid", 7);
        doThrow(new TargetApplicationException(TargetErrorCode.VERSION_CONFLICT)).when(management)
                .edit(id, "Valid", "com.example.valid", 6);
        mvc.perform(post("/applications/integrated/" + id).param("name", "Valid").param("basePackage", "com.example.valid")
                        .param("version", "6"))
                .andExpect(status().isOk()).andExpect(model().attributeHasErrors("integrationForm"));
        doThrow(new TargetApplicationException(TargetErrorCode.ENABLED_LIMIT_REACHED)).when(management)
                .setEnabled(id, true, 7);
        mvc.perform(post("/applications/integrated/" + id + "/enabled").param("enabled", "true").param("expectedVersion", "7"))
                .andExpect(status().isConflict());
        UUID missing = UUID.randomUUID();
        when(management.find(missing)).thenThrow(new TargetApplicationException(TargetErrorCode.APPLICATION_NOT_FOUND));
        mvc.perform(get("/applications/integrated/" + missing + "/edit")).andExpect(status().isNotFound());
    }

    private static RegistrationRequest registration() {
        return new RegistrationRequest(1, APPLICATION_KEY, INSTANCE_ID, "Synthetic lease app", "com.example.lease",
                START.minusSeconds(3600), ENDPOINT, "1", List.of("events", "heartbeat"));
    }

    private static HeartbeatRequest heartbeat() {
        return new HeartbeatRequest(1, APPLICATION_KEY, INSTANCE_ID, registration().bootTime(), ENDPOINT, "1");
    }

    private static void assertPresence(IntegratedApplication application, boolean connected, String state) {
        assertThat(application.connectionState()).isEqualTo(state);
        assertThat(application.instances()).hasSize(1);
        assertThat(application.instances().getFirst().connected()).isEqualTo(connected);
        assertThat(application.instances().getFirst().connectionState()).isEqualTo(state);
    }

    private static final class Fixture {
        private final MutableClock clock = new MutableClock(START);
        private final Map<String, IntegratedApplicationEntity> applications = new LinkedHashMap<>();
        private final Map<UUID, IntegratedInstanceEntity> instances = new LinkedHashMap<>();
        private final MonitoredApplicationRepository files = mock(MonitoredApplicationRepository.class);
        private final JpaIntegrationApplicationAdapter adapter;

        private Fixture() {
            SpringDataIntegratedApplicationRepository apps = mock(SpringDataIntegratedApplicationRepository.class);
            SpringDataIntegratedInstanceRepository runs = mock(SpringDataIntegratedInstanceRepository.class);
            when(apps.findByApplicationKey(anyString())).thenAnswer(call -> Optional.ofNullable(applications.get(call.getArgument(0))));
            when(apps.findAll()).thenAnswer(call -> new ArrayList<>(applications.values()));
            when(apps.findById(any(UUID.class))).thenAnswer(call -> applications.values().stream()
                    .filter(entity -> entity.getId().equals(call.getArgument(0))).findFirst());
            when(apps.saveAndFlush(any(IntegratedApplicationEntity.class))).thenAnswer(call -> {
                IntegratedApplicationEntity entity = call.getArgument(0);
                applications.put(entity.getApplicationKey(), entity);
                return entity;
            });
            when(apps.count()).thenAnswer(call -> (long) applications.size());
            when(apps.countByEnabledTrue()).thenAnswer(call -> applications.values().stream()
                    .filter(IntegratedApplicationEntity::isEnabled).count());
            when(runs.findByApplicationIdAndInstanceId(any(UUID.class), any(UUID.class))).thenAnswer(call -> {
                IntegratedInstanceEntity instance = instances.get(call.getArgument(1));
                return instance != null && instance.getApplicationId().equals(call.getArgument(0))
                        ? Optional.of(instance) : Optional.empty();
            });
            when(runs.findByApplicationId(any(UUID.class))).thenAnswer(call -> instances.values().stream()
                    .filter(instance -> instance.getApplicationId().equals(call.getArgument(0))).toList());
            when(runs.save(any(IntegratedInstanceEntity.class))).thenAnswer(call -> {
                IntegratedInstanceEntity instance = call.getArgument(0);
                instances.put(instance.getInstanceId(), instance);
                return instance;
            });
            when(runs.count()).thenAnswer(call -> (long) instances.size());
            adapter = new JpaIntegrationApplicationAdapter(apps, runs, files, clock);
            org.springframework.test.util.ReflectionTestUtils.setField(adapter, "jdbc", mock(org.springframework.jdbc.core.JdbcTemplate.class));
        }

        private DefaultIntegrationService service() {
            IntegrationProperties properties = new IntegrationProperties();
            properties.setToken(TOKEN);
            return new DefaultIntegrationService(adapter, properties, clock);
        }

        private IntegratedApplicationManagementService management() {
            return new IntegratedApplicationManagementService(adapter, files, clock);
        }
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now;
        private final ZoneId zone;

        private MutableClock(Instant initial) { this(new AtomicReference<>(initial), ZoneOffset.UTC); }
        private MutableClock(AtomicReference<Instant> now, ZoneId zone) { this.now = now; this.zone = zone; }
        private void set(Instant value) { now.set(value); }
        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zone) { return new MutableClock(now, zone); }
        @Override public Instant instant() { return now.get(); }
    }
}
