package com.conxist.knowledge.config;

import java.time.Clock;
import com.conxist.capture.MeetingLibrary;
import com.conxist.knowledge.Embedder;
import com.conxist.knowledge.KnowledgeSearch;
import com.conxist.knowledge.application.IndexMeetings;
import com.conxist.knowledge.application.KnowledgeStore;
import com.conxist.knowledge.application.SearchKnowledge;
import com.conxist.knowledge.application.WorkspaceKnowledge;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.sources.SourceCatalog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires knowledge search (ADR 0070): the settings, the indexing passes and the search. */
@Configuration(proxyBeanMethods = false)
class KnowledgeConfiguration {

    @Bean
    WorkspaceKnowledge workspaceKnowledge(KnowledgeStore store, SourceCatalog sources, CurrentWorkspace workspace,
            Clock clock) {
        return new WorkspaceKnowledge(store, sources, workspace, clock);
    }

    @Bean
    IndexMeetings indexMeetings(KnowledgeStore store, SourceCatalog sources, MeetingLibrary library, Embedder embedder,
            WorkspaceKnowledge knowledge, CurrentWorkspace workspace, Clock clock,
            @Value("${conxist.knowledge.meetings-per-pass}") int perPass) {
        return new IndexMeetings(store, sources, library, embedder, knowledge, workspace, clock, perPass);
    }

    @Bean
    KnowledgeSearch knowledgeSearch(KnowledgeStore store, MeetingLibrary library, Embedder embedder,
            WorkspaceKnowledge knowledge, CurrentWorkspace workspace) {
        return new SearchKnowledge(store, library, embedder, knowledge, workspace);
    }
}
