package com.conxist.flows.config;

import java.time.Clock;
import com.conxist.agents.AgentCards;
import com.conxist.agents.AgentUsers;
import com.conxist.connectors.PlaudAccess;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.flows.application.CreateFlow;
import com.conxist.flows.application.DeleteFlow;
import com.conxist.flows.application.FlowBook;
import com.conxist.flows.application.FlowRepository;
import com.conxist.flows.application.FlowsUsingAgents;
import com.conxist.flows.application.ListFlows;
import com.conxist.flows.application.ReadFlow;
import com.conxist.flows.application.SaveFlow;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.UnitOfWork;
import com.conxist.sources.SourceCatalog;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the flow use cases to their adapters. */
@Configuration(proxyBeanMethods = false)
class FlowsConfiguration {

    @Bean
    FlowBook flowBook(FlowRepository flows, CurrentWorkspace workspace, AgentCards agents, SourceCatalog sources,
            PlaudAccess connections, StoredFileLabels folders, UnitOfWork unitOfWork, Clock clock) {
        return new FlowBook(flows, workspace, agents, sources, connections, folders, unitOfWork, clock);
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

    @Bean
    AgentUsers flowsUsingAgents(FlowRepository flows) {
        return new FlowsUsingAgents(flows);
    }
}
