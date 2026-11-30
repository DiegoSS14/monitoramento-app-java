package dev.logcontext.monitor.adapter.out.persistence;

import dev.logcontext.monitor.core.model.InitialPosition;
import dev.logcontext.monitor.core.model.LogSource;
import dev.logcontext.monitor.core.model.MonitoredApplication;
import dev.logcontext.monitor.core.model.SourceState;
import dev.logcontext.monitor.core.model.SourceType;
import dev.logcontext.monitor.core.port.MonitoredApplicationRepository;
import dev.logcontext.monitor.application.target.TargetApplicationException;
import dev.logcontext.monitor.application.target.TargetErrorCode;
import dev.logcontext.monitor.application.target.TargetApplicationService;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases.CreateApplication;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases.SourceInput;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases.UpdateApplication;
import dev.logcontext.monitor.core.port.LogSourceAccess;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DataJpaTest(properties = "spring.datasource.url=jdbc:h2:mem:target-application-persistence;DB_CLOSE_DELAY=-1")
@Import(MonitoredApplicationPersistenceAdapter.class)
class MonitoredApplicationPersistenceAdapterTest {
    @Autowired MonitoredApplicationRepository repository;
    @Autowired JdbcTemplate jdbc;
    @PersistenceContext EntityManager entityManager;

    @Test
    void flywayRoundTripPreservesSourcesAndJpaVersion() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        UUID id = UUID.randomUUID();
        LogSource source = new LogSource(UUID.randomUUID(), id, SourceType.FILE, "logs", "server.log",
                InitialPosition.END, SourceState.WAITING_FILE, true, 1);
        MonitoredApplication saved = repository.save(new MonitoredApplication(id, "orders", "dev.example.orders",
                "java-spring", true, now, now, 0, 1, List.of(source)));
        MonitoredApplication loaded = repository.findById(id).orElseThrow();
        assertThat(loaded.name()).isEqualTo("orders");
        assertThat(loaded.sources()).containsExactly(source);
        assertThat(loaded.version()).isEqualTo(saved.version());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"version\" = '2'", Integer.class))
                .isEqualTo(1);

        MonitoredApplication renamed = new MonitoredApplication(id, "orders-prod", loaded.basePackage(),
                loaded.parserId(), true, loaded.createdAt(), now.plusSeconds(1), loaded.version(), 1, loaded.sources());
        MonitoredApplication updated = repository.save(renamed);
        assertThat(updated.version()).isGreaterThan(loaded.version());
        assertThat(repository.findById(id).orElseThrow().sources()).containsExactly(source);
        assertThatThrownBy(() -> repository.save(new MonitoredApplication(id, "stale-write", loaded.basePackage(),
                loaded.parserId(), true, loaded.createdAt(), now.plusSeconds(2), loaded.version(), 1,
                loaded.sources())))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        exception -> assertThat(exception.code()).isEqualTo(TargetErrorCode.VERSION_CONFLICT));
    }

    @Test
    void foreignKeyAndDuplicateSourceConstraintAreEnforced() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO log_source "
                        + "(id, application_id, source_type, root_id, relative_path, initial_position, state, revision) "
                        + "VALUES (?, ?, 'FILE', 'logs', 'orphan.log', 'END', 'READY', 1)", UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
        UUID appId = UUID.randomUUID();
        Instant now = Instant.now();
        repository.save(new MonitoredApplication(appId, "orphan-test", "dev.example.test", "java-spring", true,
                now, now, 0, 1, List.of()));
        UUID firstSource = UUID.randomUUID();
        jdbc.update("INSERT INTO log_source (id, application_id, source_type, root_id, relative_path, "
                        + "initial_position, state, revision) VALUES (?, ?, 'FILE', 'logs', 'same.log', 'END', 'READY', 1)",
                firstSource, appId);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO log_source (id, application_id, source_type, root_id, "
                        + "relative_path, initial_position, state, revision) "
                        + "VALUES (?, ?, 'FILE', 'logs', 'same.log', 'END', 'READY', 1)", UUID.randomUUID(), appId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void removingSourceArchivesRowAndReaddingReusesItsIdentityWithNewRevision() {
        LogSourceAccess access = mock(LogSourceAccess.class);
        when(access.validate(any(), anyString(), anyString()))
                .thenReturn(new LogSourceAccess.SourceValidation(SourceState.READY));
        TargetApplicationService service = new TargetApplicationService(repository, access);
        MonitoredApplication initial = service.create(new CreateApplication("archive-test", "dev.example.archive",
                "java-spring", List.of(source("active.log"), source("removed.log"))));
        initial = service.setEnabled(initial.id(), false, initial.version());
        LogSource removed = initial.sources().stream().filter(source -> source.relativePath().equals("removed.log"))
                .findFirst().orElseThrow();

        MonitoredApplication afterRemoval = service.update(initial.id(), new UpdateApplication(initial.name(),
                initial.basePackage(), initial.parserId(), initial.version(), List.of(source("active.log"))));
        assertThat(afterRemoval.configurationRevision()).isEqualTo(initial.configurationRevision() + 1);

        entityManager.flush();
        entityManager.clear();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM log_source WHERE id = ?", Integer.class,
                removed.id())).isEqualTo(1);
        LogSource archived = repository.findById(initial.id()).orElseThrow().sources().stream()
                .filter(source -> source.id().equals(removed.id())).findFirst().orElseThrow();
        assertThat(archived.configured()).isFalse();
        assertThat(archived.revision()).isEqualTo(2);
        assertThat(repository.findById(initial.id()).orElseThrow().sources()).contains(archived);

        // A read of archived history does not reconfigure it; only explicit resubmission does.
        assertThat(repository.findById(initial.id()).orElseThrow().sources().stream()
                .filter(source -> source.id().equals(removed.id())).findFirst().orElseThrow().configured()).isFalse();
        MonitoredApplication afterReadd = service.update(initial.id(), new UpdateApplication(afterRemoval.name(),
                afterRemoval.basePackage(), afterRemoval.parserId(), afterRemoval.version(),
                List.of(source("active.log"), source("removed.log"))));
        assertThat(afterReadd.configurationRevision()).isEqualTo(afterRemoval.configurationRevision() + 1);

        entityManager.flush();
        entityManager.clear();
        LogSource reloaded = repository.findById(initial.id()).orElseThrow().sources().stream()
                .filter(source -> source.id().equals(removed.id())).findFirst().orElseThrow();
        assertThat(afterReadd.version()).isGreaterThan(afterRemoval.version());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM log_source WHERE id = ?", Integer.class,
                removed.id())).isEqualTo(1);
        assertThat(reloaded.configured()).isTrue();
        assertThat(reloaded.revision()).isEqualTo(3);
    }

    private SourceInput source(String path) {
        return new SourceInput(SourceType.FILE, "logs", path, InitialPosition.END, false);
    }
}
