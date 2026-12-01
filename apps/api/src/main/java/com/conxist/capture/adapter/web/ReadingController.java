package com.conxist.capture.adapter.web;

import com.conxist.capture.application.ReadFolders;
import com.conxist.capture.application.ReadFolders.FileReading;
import com.conxist.capture.application.ReadFolders.FolderReading;
import com.conxist.capture.application.ReadFolders.ReadingFolder;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** "Agents can read" on a folder or file of the workspace's storage (ADR 0038). */
@RestController
@RequestMapping("/api/storage/reading")
class ReadingController {

    private final ReadFolders readFolders;

    ReadingController(ReadFolders readFolders) {
        this.readFolders = readFolders;
    }

    record FolderSwitch(@NotBlank @Size(max = 900) String folder, @NotNull Boolean on) {
    }

    record FileSwitch(@NotBlank @Size(max = 900) String path, @NotNull Boolean on) {
    }

    @GetMapping
    List<ReadingFolder> reading() {
        return readFolders.reading();
    }

    @PutMapping
    FolderReading folder(@Valid @RequestBody FolderSwitch request) {
        return request.on() ? readFolders.turnOn(request.folder()) : readFolders.turnOff(request.folder());
    }

    @PutMapping("/file")
    FileReading file(@Valid @RequestBody FileSwitch request) {
        return readFolders.file(request.path(), request.on());
    }
}
