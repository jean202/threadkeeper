package com.jean325.threadkeeper.provider.application;

import com.jean325.threadkeeper.drift.application.DriftService;
import com.jean325.threadkeeper.global.error.ApiException;
import com.jean325.threadkeeper.provider.domain.ProviderConnection;
import com.jean325.threadkeeper.provider.domain.ProviderConnectionRepository;
import com.jean325.threadkeeper.provider.domain.ProviderType;
import com.jean325.threadkeeper.provider.dto.CreateProviderConnectionRequest;
import com.jean325.threadkeeper.provider.dto.BridgeImportPayload;
import com.jean325.threadkeeper.provider.dto.ImportSourceSessionsRequest;
import com.jean325.threadkeeper.provider.dto.LatestImportResponse;
import com.jean325.threadkeeper.provider.dto.ProviderConnectionResponse;
import com.jean325.threadkeeper.provider.dto.ResetConnectionImportsResponse;
import com.jean325.threadkeeper.provider.dto.RunProviderImportRequest;
import com.jean325.threadkeeper.snapshot.domain.SnapshotType;
import com.jean325.threadkeeper.snapshot.domain.ThreadSnapshot;
import com.jean325.threadkeeper.snapshot.domain.ThreadSnapshotRepository;
import com.jean325.threadkeeper.source.domain.SourceSession;
import com.jean325.threadkeeper.source.domain.SourceSessionRepository;
import com.jean325.threadkeeper.source.dto.SourceSessionResponse;
import com.jean325.threadkeeper.thread.domain.ThreadStatus;
import com.jean325.threadkeeper.thread.domain.Thread;
import com.jean325.threadkeeper.thread.domain.ThreadPriority;
import com.jean325.threadkeeper.thread.domain.ThreadRepository;
import java.time.Instant;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProviderConnectionService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ProviderConnectionService.class);

    /** How many recent sessions the settings screen shows. */
    private static final int RECENT_SESSION_LIMIT = 5;

    private final ProviderConnectionRepository providerConnectionRepository;
    private final ThreadRepository threadRepository;
    private final SourceSessionRepository sourceSessionRepository;
    private final ThreadSnapshotRepository threadSnapshotRepository;
    private final BridgeImportClient bridgeImportClient;
    private final DriftService driftService;

    public ProviderConnectionService(
            ProviderConnectionRepository providerConnectionRepository,
            ThreadRepository threadRepository,
            SourceSessionRepository sourceSessionRepository,
            ThreadSnapshotRepository threadSnapshotRepository,
            BridgeImportClient bridgeImportClient,
            DriftService driftService
    ) {
        this.providerConnectionRepository = providerConnectionRepository;
        this.threadRepository = threadRepository;
        this.sourceSessionRepository = sourceSessionRepository;
        this.threadSnapshotRepository = threadSnapshotRepository;
        this.bridgeImportClient = bridgeImportClient;
        this.driftService = driftService;
    }

    @Transactional(readOnly = true)
    public List<ProviderConnectionResponse> listConnections() {
        return providerConnectionRepository.findAll()
                .stream()
                .map(connection -> ProviderConnectionResponse.from(
                        connection,
                        sourceSessionRepository.countByProviderConnectionId(connection.getId())
                ))
                .toList();
    }

    @Transactional
    public ProviderConnectionResponse createConnection(CreateProviderConnectionRequest request) {
        ProviderConnection connection = new ProviderConnection(
                request.provider(),
                request.accountLabel(),
                request.homePath()
        );
        return ProviderConnectionResponse.from(providerConnectionRepository.save(connection));
    }

    @Transactional
    public List<SourceSessionResponse> importSourceSessions(Long connectionId, ImportSourceSessionsRequest request) {
        ProviderConnection connection = getConnectionOrThrow(connectionId);
        List<SourceSession> imported = request.sourceSessions().stream()
                .map(item -> importSingle(connection, item))
                .toList();
        connection.markImported();

        // An import is the main way a thread's activity changes, so re-judge
        // drift once per affected thread rather than once per session.
        Map<Long, Thread> touchedThreads = new LinkedHashMap<>();
        for (SourceSession session : imported) {
            if (session.getThread() != null) {
                touchedThreads.putIfAbsent(session.getThread().getId(), session.getThread());
            }
        }
        touchedThreads.values().forEach(driftService::evaluate);

        return imported.stream().map(SourceSessionResponse::from).toList();
    }

    @Transactional
    public List<SourceSessionResponse> runImport(Long connectionId, RunProviderImportRequest request) {
        ProviderConnection connection = getConnectionOrThrow(connectionId);
        String target = connection.getProvider().name().toLowerCase(Locale.ROOT);
        String homePath = connection.getHomePath();
        if (("codex".equals(target) || "claude".equals(target)) && homePath != null && !homePath.isBlank()) {
            Path root = Path.of(homePath).normalize();
            if (!root.isAbsolute() || root.equals(Path.of(System.getProperty("user.home")).normalize())) {
                throw new ApiException("INVALID_SESSION_ROOT",
                        "Use an absolute sessions/projects directory, not the user home.", HttpStatus.BAD_REQUEST);
            }
        }
        if (request.target() != null && !target.equals(request.target().trim().toLowerCase(Locale.ROOT))) {
            throw new ApiException("IMPORT_TARGET_MISMATCH", "Import one provider per connection.", HttpStatus.BAD_REQUEST);
        }
        request = new RunProviderImportRequest(request.migratorPath(), request.bridgePath(),
                request.profile(), target, request.includeSensitive());
        BridgeImportPayload payload = bridgeImportClient.runImport(request, connection.getHomePath());
        ImportSourceSessionsRequest importRequest = new ImportSourceSessionsRequest(
                request.profile() == null ? "full" : request.profile(),
                request.includeSensitive(),
                payload.sourceSessions().stream()
                        .map(item -> new ImportSourceSessionsRequest.SourceSessionImportRequest(
                                null,                       // threadId
                                item.projectKey(),
                                item.provider(),
                                item.providerSessionKey(),
                                item.sourceType(),
                                item.sourcePath(),
                                item.title(),
                                item.metadataJson(),
                                item.originalIntent(),
                                item.nextAction(),
                                item.startedAt(),
                                item.lastActivityAt()
                        ))
                        .toList()
        );
        return importSourceSessions(connectionId, importRequest);
    }

    @Transactional
    public void recordImportFailure(Long connectionId, Exception failure) {
        providerConnectionRepository.findById(connectionId).ifPresent(connection -> {
            String reason = failure instanceof ApiException api ? api.getCode() : failure.getClass().getSimpleName();
            String diagnostic = failure instanceof ApiException api ? api.getMessage() : reason;
            if (diagnostic.length() > 500) diagnostic = diagnostic.substring(0, 500);
            log.warn("Import failed: connection={} code={} diagnostic={}", connectionId, reason, diagnostic);
            connection.markImportFailed("가져오기 실패 (" + reason + "): " + diagnostic);
        });
    }

    /**
     * Ingestion status for the provider settings screen. The counts come from
     * aggregate queries and only the handful of sessions actually shown are
     * loaded, so a connection with thousands of imports stays cheap to render.
     */
    @Transactional(readOnly = true)
    public LatestImportResponse latestImport(Long connectionId) {
        ProviderConnection connection = getConnectionOrThrow(connectionId);

        List<SourceSession> recent = sourceSessionRepository
                .findAllByProviderConnectionIdOrderByImportedAtDesc(
                        connectionId, PageRequest.of(0, RECENT_SESSION_LIMIT));

        return new LatestImportResponse(
                connection.getId(),
                connection.getProvider().name(),
                connection.getStatus().name(),
                connection.getLastImportAt(),
                connection.getLastErrorMessage(),
                sourceSessionRepository.countByProviderConnectionId(connectionId),
                sourceSessionRepository.countDistinctThreadsByProviderConnectionId(connectionId),
                // The list is newest first, so the head carries the newest import.
                recent.isEmpty() ? null : recent.get(0).getImportedAt(),
                recent.stream().map(SourceSessionResponse::from).toList()
        );
    }

    @Transactional
    public ResetConnectionImportsResponse resetConnectionImports(Long connectionId) {
        ProviderConnection connection = getConnectionOrThrow(connectionId);

        List<SourceSession> sessions = sourceSessionRepository.findAllByProviderConnectionId(connectionId);

        List<Long> candidateThreadIds = sessions.stream()
                .map(s -> s.getThread().getId())
                .distinct()
                .toList();

        // Only delete threads that have NO remaining source_sessions from another connection.
        List<Long> threadsToDelete = candidateThreadIds.stream()
                .filter(tid -> sourceSessionRepository
                        .countByThreadIdAndProviderConnectionIdNot(tid, connectionId) == 0)
                .toList();

        long snapshotsDeleted = 0;
        if (!threadsToDelete.isEmpty()) {
            long before = threadSnapshotRepository.count();
            threadSnapshotRepository.deleteAllByThreadIdIn(threadsToDelete);
            snapshotsDeleted = before - threadSnapshotRepository.count();
        }

        long sourceSessionsDeleted = sessions.size();
        sourceSessionRepository.deleteAllByProviderConnectionId(connectionId);

        long threadsDeleted = 0;
        if (!threadsToDelete.isEmpty()) {
            threadRepository.deleteAllByIdIn(threadsToDelete);
            threadsDeleted = threadsToDelete.size();
        }

        return new ResetConnectionImportsResponse(threadsDeleted, sourceSessionsDeleted, snapshotsDeleted);
    }

    private ProviderConnection getConnectionOrThrow(Long connectionId) {
        return providerConnectionRepository.findById(connectionId)
                .orElseThrow(() -> new ApiException(
                        "PROVIDER_CONNECTION_NOT_FOUND",
                        "The requested provider connection does not exist.",
                        HttpStatus.NOT_FOUND
                ));
    }

    private SourceSession importSingle(
            ProviderConnection connection,
            ImportSourceSessionsRequest.SourceSessionImportRequest item
    ) {
        ProviderType providerType = ProviderType.valueOf(item.provider());
        Instant startedAt = parseInstantOrNull(item.startedAt());
        Instant lastActivityAt = parseInstantOrNull(item.lastActivityAt());

        SourceSession existing = sourceSessionRepository
                .findByProviderConnectionIdAndProviderSessionKey(connection.getId(), item.providerSessionKey())
                .orElse(null);
        if (existing != null) {
            boolean activityChanged = !Objects.equals(existing.getLastActivityAt(), lastActivityAt)
                    || !Objects.equals(existing.getTitle(), item.title());
            String previousTitle = existing.getTitle();
            existing.refreshFromImport(item.sourcePath(), item.sourceType(), item.title(), item.metadataJson(), startedAt, lastActivityAt);
            // Refresh thread: advance nextAction + lastActivity; keep originalIntent stable (pass null).
            existing.getThread().refreshImportedSession(item.nextAction(), lastActivityAt);
            // ...unless the first import could only give it placeholders, which
            // a better-informed bridge can now replace.
            existing.getThread().adoptImportedNaming(previousTitle, item.title(), item.originalIntent());
            if (activityChanged) threadSnapshotRepository.save(new ThreadSnapshot(
                    existing.getThread(),
                    SnapshotType.PROGRESS,
                    "Refreshed imported source session from " + providerType.name() + ".",
                    "Review updated context.",
                    null,
                    null,
                    null
            ));
            return existing;
        }

        ResolvedThread resolved = findOrCreateThreadForImport(providerType, item);
        Thread thread = resolved.thread();
        if (resolved.created()) {
            thread.applyImportedSession(item.originalIntent(), item.nextAction(), lastActivityAt);
        } else {
            thread.refreshImportedSession(item.nextAction(), lastActivityAt);
        }

        SourceSession sourceSession = sourceSessionRepository.save(new SourceSession(
                thread,
                connection,
                item.providerSessionKey(),
                providerType,
                item.sourcePath(),
                item.sourceType(),
                item.title(),
                item.metadataJson(),
                startedAt,
                lastActivityAt
        ));

        threadSnapshotRepository.save(new ThreadSnapshot(
                thread,
                SnapshotType.PROGRESS,
                "Imported source session from " + providerType.name() + ".",
                "Review imported thread and decide whether to merge or continue.",
                null,
                null,
                null
        ));

        return sourceSession;
    }

    private static Instant parseInstantOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (Exception ex) {
            return null;
        }
    }

    private record ResolvedThread(Thread thread, boolean created) {}

    private ResolvedThread findOrCreateThreadForImport(
            ProviderType providerType,
            ImportSourceSessionsRequest.SourceSessionImportRequest item
    ) {
        if (item.threadId() != null) {
            Thread explicitThread = threadRepository.findById(item.threadId())
                    .orElseThrow(() -> new ApiException(
                            "THREAD_NOT_FOUND",
                            "The requested thread does not exist.",
                            HttpStatus.NOT_FOUND
                    ));
            return new ResolvedThread(explicitThread, false);
        }

        boolean isSessionImport = "session".equalsIgnoreCase(item.sourceType());
        String title = item.title() == null || item.title().isBlank()
                ? providerType.name() + " " + item.sourceType() + " session"
                : item.title();

        if (!isSessionImport) {
            // Legacy aggregate path retains the title-merge behavior.
            if (item.projectKey() != null && !item.projectKey().isBlank()) {
                Thread sameProjectAndTitle = threadRepository
                        .findTopByProjectKeyIgnoreCaseAndTitleIgnoreCaseAndStatusOrderByLastActivityAtDesc(
                                item.projectKey(),
                                title,
                                ThreadStatus.ACTIVE
                        );
                if (sameProjectAndTitle != null) {
                    return new ResolvedThread(sameProjectAndTitle, false);
                }
            }

            Thread existingByTitle = threadRepository.findTopByTitleIgnoreCaseAndStatusOrderByLastActivityAtDesc(
                    title,
                    ThreadStatus.ACTIVE
            );
            if (existingByTitle != null) {
                return new ResolvedThread(existingByTitle, false);
            }
        }

        return new ResolvedThread(threadRepository.save(new Thread(
                item.projectKey() == null || item.projectKey().isBlank()
                        ? "imported-" + providerType.name().toLowerCase()
                        : item.projectKey(),
                title,
                ThreadPriority.MEDIUM,
                Thread.importPlaceholderIntent(providerType.name(), item.sourceType()),
                "Review imported context and set next action.",
                "Thread is classified and linked to a concrete task."
        )), true);
    }
}
