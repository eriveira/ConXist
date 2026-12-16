package com.conxist.knowledge.adapter.schedule;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import jakarta.annotation.PreDestroy;
import com.conxist.knowledge.application.IndexMeetings;
import com.conxist.platform.WorkspaceDirectory;
import com.conxist.platform.WorkspaceScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * One indexing pass for every workspace, as that workspace, so new and edited meetings become searchable on their own.
 * A pass can wait minutes on the embedding model, so it runs on a thread of its own, never on the scheduler's one
 * thread, which also runs the gate clock and the recorder sync; a tick that finds a pass still running skips.
 */
@Component
class ScheduledIndexing {

    private static final Logger log = LoggerFactory.getLogger(ScheduledIndexing.class);
    private static final String JOB_LOG_KEY = "requestId";

    private final IndexMeetings index;
    private final WorkspaceDirectory workspaces;
    private final ExecutorService passes = Executors.newSingleThreadExecutor(Thread.ofVirtual()
            .name("knowledge-index").factory());
    private final AtomicBoolean running = new AtomicBoolean();

    ScheduledIndexing(IndexMeetings index, WorkspaceDirectory workspaces) {
        this.index = index;
        this.workspaces = workspaces;
    }

    @Scheduled(initialDelayString = "${conxist.knowledge.index-interval}",
            fixedDelayString = "${conxist.knowledge.index-interval}")
    void indexAll() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            passes.execute(() -> {
                MDC.put(JOB_LOG_KEY, "knowledge-index-" + UUID.randomUUID());
                try {
                    workspaces.ids().forEach(this::indexWorkspace);
                } finally {
                    MDC.remove(JOB_LOG_KEY);
                    running.set(false);
                }
            });
        } catch (RuntimeException rejected) {
            running.set(false);
        }
    }

    @PreDestroy
    void stop() {
        passes.shutdownNow();
    }

    /** One workspace failing does not stop the others. */
    private void indexWorkspace(UUID workspaceId) {
        try {
            WorkspaceScope.run(workspaceId, index::pass);
        } catch (RuntimeException failure) {
            log.error("Indexing failed for workspace {}: {}", workspaceId, failure.getClass().getSimpleName());
        }
    }
}
