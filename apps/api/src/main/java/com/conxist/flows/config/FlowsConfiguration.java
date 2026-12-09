package com.conxist.flows.config;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.conxist.agents.AgentCards;
import com.conxist.agents.AgentUsers;
import com.conxist.capture.MeetingLibrary;
import com.conxist.connectors.FolderFiles;
import com.conxist.connectors.LiveMeetings;
import com.conxist.connectors.PlaudAccess;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.flows.application.CreateFlow;
import com.conxist.flows.application.DeleteFlow;
import com.conxist.flows.application.FlowBook;
import com.conxist.flows.application.FlowRepository;
import com.conxist.flows.application.FlowRunRepository;
import com.conxist.flows.application.FlowRunner;
import com.conxist.flows.application.FlowVersionRepository;
import com.conxist.flows.application.FlowVersions;
import com.conxist.flows.application.GateChecks;
import com.conxist.flows.application.FlowsUsingAgents;
import com.conxist.flows.application.ListFlows;
import com.conxist.flows.application.ReadFlow;
import com.conxist.flows.application.RunFlows;
import com.conxist.flows.application.SaveFlow;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.UnitOfWork;
import com.conxist.runs.AgentRuns;
import com.conxist.sources.SourceCatalog;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the flow use cases to their adapters. */
@Configuration(proxyBeanMethods = false)
class FlowsConfiguration {

    @Bean
    FlowBook flowBook(FlowRepository flows, FlowVersionRepository versions, CurrentWorkspace workspace,
            AgentCards agents, SourceCatalog sources, PlaudAccess connections, StoredFileLabels folders,
            UnitOfWork unitOfWork, Clock clock) {
        return new FlowBook(flows, versions, workspace, agents, sources, connections, folders, unitOfWork, clock);
    }

    @Bean
    FlowVersions flowVersions(FlowBook book) {
        return new FlowVersions(book);
    }

    @Bean
    CreateFlow createFlow(FlowBook book) {
        return new CreateFlow(book);
    }

    @Bean
    ListFlows listFlows(FlowBook book) {
        return new ListFlows(book);
    }

    @Bean
    ReadFlow readFlow(FlowBook book) {
        return new ReadFlow(book);
    }

    @Bean
    SaveFlow saveFlow(FlowBook book) {
        return new SaveFlow(book);
    }

    @Bean
    DeleteFlow deleteFlow(FlowBook book) {
        return new DeleteFlow(book);
    }

    /** Flow runs' boxes, each on its own virtual thread (ADR 0054); a model call mostly waits. */
    @Bean(destroyMethod = "shutdownNow")
    ExecutorService flowRunThreads() {
        return Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("flow-run-", 0).factory());
    }

    @Bean
    FlowRunner flowRunner(FlowRunRepository runs, GateChecks gates, AgentRuns agents, MeetingLibrary library, LiveMeetings live,
            StoredFileLabels folders, FolderFiles files, ExecutorService flowRunThreads, Clock clock) {
        return new FlowRunner(runs, gates, agents, library, live, folders, files, flowRunThreads, clock);
    }

    @Bean
    RunFlows runFlows(FlowBook book, FlowRunRepository runs, GateChecks gates, FlowRunner runner) {
        return new RunFlows(book, runs, gates, runner);
    }

    @Bean
    AgentUsers flowsUsingAgents(FlowRepository flows, FlowVersionRepository versions) {
        return new FlowsUsingAgents(flows, versions);
    }
}
