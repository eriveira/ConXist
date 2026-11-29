package com.conxist.connectors.adapter.web;

import com.conxist.connectors.application.ManageStorage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The workspace's storage in Settings › Connections (ADR 0033): which bucket it keeps files in, a check before
 * connecting, connect or switch, check again, disconnect.
 */
@RestController
@RequestMapping("/api/storage")
class StorageController {

    private final ManageStorage storage;

    StorageController(ManageStorage storage) {
        this.storage = storage;
    }

    /** The workspace's storage; 204 when it keeps files in ConXist. */
    @GetMapping
    ResponseEntity<ManageStorage.StorageView> current() {
        return storage.current().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** Writes, reads and removes a test file with the typed key; saves nothing. */
    @PostMapping("/check")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void check(@Valid @RequestBody R2Request request) {
        storage.check(request.form());
    }

    /** Connects R2 after the same check; {@code replace} switches from the storage connected before. */
    @PutMapping
    ManageStorage.StorageView connect(@Valid @RequestBody R2Request request) {
        return storage.connect(request.form(), Boolean.TRUE.equals(request.replace()));
    }

    @PostMapping("/test")
    ManageStorage.StorageView test() {
        return storage.test();
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnect() {
        storage.disconnect();
    }

    record R2Request(@NotNull @Size(max = 64) String accountId, @NotNull @Size(max = 63) String bucket,
            @Size(max = 300) String folder, @NotNull @Size(max = 128) String accessKeyId,
            @NotNull @Size(max = 200) String secret, Boolean replace) {

        ManageStorage.R2Form form() {
            return new ManageStorage.R2Form(accountId, bucket, folder, accessKeyId, secret);
        }

        @Override
        public String toString() {
            return "R2Request[" + accountId + "/" + bucket + "]";
        }
    }
}
