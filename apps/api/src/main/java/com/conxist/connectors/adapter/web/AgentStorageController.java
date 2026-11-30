package com.conxist.connectors.adapter.web;

import java.util.List;
import com.conxist.connectors.application.ManageAgentStorage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Settings › Connections › storage: what agents may do in the workspace's own storage (ADR 0037), the tools they may use
 * and the folders they may reach.
 */
@RestController
@RequestMapping("/api/storage/agents")
class AgentStorageController {

    private static final int MAX_PATH = 901;

    private final ManageAgentStorage agents;

    AgentStorageController(ManageAgentStorage agents) {
        this.agents = agents;
    }

    @GetMapping
    ManageAgentStorage.AgentStorageView view() {
        return agents.view();
    }

    @PutMapping("/tools")
    ManageAgentStorage.AgentStorageView tools(@Valid @RequestBody ToolsRequest request) {
        return agents.setTools(request.tools());
    }

    /** The storage tools Tuga may use (ADR 0040, ADR 0041). */
    @PutMapping("/tuga-tools")
    ManageAgentStorage.AgentStorageView tugaTools(@Valid @RequestBody ToolsRequest request) {
        return agents.setTugaTools(request.tools());
    }

    /** Lets Tuga write in a folder agents may write to (ADR 0041), or stops it. */
    @PutMapping("/tuga-folders")
    ManageAgentStorage.AgentStorageView tugaFolder(@Valid @RequestBody TugaFolderRequest request) {
        return agents.setTugaFolder(request.path(), request.on());
    }

    /** Adds a folder agents may reach, or changes whether they may write in it. */
    @PutMapping("/folders")
    ManageAgentStorage.AgentStorageView folder(@Valid @RequestBody FolderRequest request) {
        return agents.setFolder(request.path(), request.writable());
    }

    @DeleteMapping("/folders")
    ManageAgentStorage.AgentStorageView removeFolder(@RequestParam @Size(max = MAX_PATH) String path) {
        return agents.removeFolder(path);
    }

    record ToolsRequest(@NotNull @Size(max = 10) List<@NotNull @Size(max = 40) String> tools) {
    }

    record TugaFolderRequest(@NotNull @Size(max = MAX_PATH) String path, boolean on) {
    }

    record FolderRequest(@NotNull @Size(max = MAX_PATH) String path, boolean writable) {
    }
}
