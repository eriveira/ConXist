package com.conxist.connectors.adapter.web;

import com.conxist.connectors.application.ComputerFolders;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Choose where to save" on the computer ConXist runs on (ADR 0067): one folder of those it allows, and a new folder
 * made in one. 404 {@code computer.off} when it allows none.
 */
@RestController
@RequestMapping("/api/computer/folders")
class ComputerController {

    private final ComputerFolders computer;

    ComputerController(ComputerFolders computer) {
        this.computer = computer;
    }

    /** A folder by its absolute path, or the first allowed one. */
    @GetMapping
    ComputerFolders.FolderView folder(@RequestParam(required = false) String path) {
        return computer.folder(path);
    }

    /** Makes a folder in {@code parent} and opens it. */
    @PostMapping
    ComputerFolders.FolderView create(@Valid @RequestBody NewFolder request) {
        return computer.create(request.parent(), request.name());
    }

    record NewFolder(@NotNull @Size(max = 1000) String parent, @NotNull @Size(max = 255) String name) {
    }
}
