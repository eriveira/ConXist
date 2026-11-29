package com.conxist.connectors.adapter.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import com.conxist.connectors.application.BrowseStorage;
import com.conxist.connectors.application.ManageStorage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * The workspace's storage in Settings › Connections (ADR 0033): which bucket it keeps files in, a check before
 * connecting, connect or switch, check again, disconnect. And the storage explorer in Sources (ADR 0036): a folder of
 * the workspace's own, a file's text, a download, and a file put there as it is.
 */
@RestController
@RequestMapping("/api/storage")
class StorageController {

    private final ManageStorage storage;
    private final BrowseStorage browse;

    StorageController(ManageStorage storage, BrowseStorage browse) {
        this.storage = storage;
        this.browse = browse;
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

    /** Checks a key and lists the buckets it can see; a key for one bucket lists none ({@code listed} false). */
    @PostMapping("/r2/buckets")
    ManageStorage.BucketChoice buckets(@Valid @RequestBody KeyRequest request) {
        return storage.buckets(request.accountId(), request.accessKeyId(), request.secret());
    }

    /** Checks the key reaches a bucket by name; saves nothing. */
    @PostMapping("/r2/bucket")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reach(@Valid @RequestBody KeyRequest request) {
        storage.reach(request.accountId(), request.accessKeyId(), request.secret(), request.bucket());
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

    /** One page of a folder of the workspace's own, {@code path} relative to it (empty for the folder itself). */
    @GetMapping("/files")
    BrowseStorage.FolderView folder(@RequestParam(defaultValue = "") String path,
            @RequestParam(required = false) String cursor) {
        return browse.folder(path, cursor);
    }

    /** A text file's text, up to 200 KB, to show as plain text. */
    @GetMapping("/files/text")
    BrowseStorage.TextPreview text(@RequestParam String path) {
        return browse.text(path);
    }

    /** The file as it is kept, as an attachment the browser saves; never shown inline. */
    @GetMapping("/files/download")
    ResponseEntity<byte[]> download(@RequestParam String path) {
        BrowseStorage.FileContent file = browse.download(path);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(file.content());
    }

    /** Puts a file in a folder as it is; ConXist does not read it. {@code ifExists}: ask, replace or keep-both. */
    @PostMapping(path = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    BrowseStorage.FileEntry upload(@RequestParam(defaultValue = "") String folder, @RequestPart("file") MultipartFile file,
            @RequestParam(defaultValue = "ask") String ifExists) throws IOException {
        BrowseStorage.IfExists mode = switch (ifExists) {
            case "replace" -> BrowseStorage.IfExists.REPLACE;
            case "keep-both" -> BrowseStorage.IfExists.KEEP_BOTH;
            default -> BrowseStorage.IfExists.ASK;
        };
        return browse.upload(folder, file.getOriginalFilename(), file.getBytes(), mode);
    }

    record KeyRequest(@NotNull @Size(max = 64) String accountId, @NotNull @Size(max = 128) String accessKeyId,
            @NotNull @Size(max = 200) String secret, @Size(max = 63) String bucket) {

        @Override
        public String toString() {
            return "KeyRequest[" + accountId + "]";
        }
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
