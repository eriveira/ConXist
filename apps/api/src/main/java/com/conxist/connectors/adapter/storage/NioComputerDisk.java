package com.conxist.connectors.adapter.storage;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import com.conxist.connectors.application.ComputerDisk;
import com.conxist.connectors.domain.InvalidStorage;

/**
 * The computer's own disk through {@code java.nio} (ADR 0067). A name is always one part of a path, links are never
 * listed, and a file is opened without following a link, so a write lands in the folder it names or fails.
 */
public final class NioComputerDisk implements ComputerDisk {

    private static final LinkOption NOFOLLOW = LinkOption.NOFOLLOW_LINKS;

    @Override
    public Optional<String> realFolder(String folder) {
        try {
            Path real = Path.of(folder).toRealPath();
            if (!Files.isDirectory(real, NOFOLLOW)) {
                return Optional.empty();
            }
            String path = real.toString();
            return Optional.of(path.endsWith("/") ? path : path + "/");
        } catch (IOException | SecurityException gone) {
            return Optional.empty();
        }
    }

    @Override
    public Listing list(String folder) {
        List<String> folders = new ArrayList<>();
        List<String> files = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(Path.of(folder))) {
            for (Path entry : entries) {
                BasicFileAttributes attributes;
                try {
                    attributes = Files.readAttributes(entry, BasicFileAttributes.class, NOFOLLOW);
                } catch (IOException unreadable) {
                    continue;
                }
                String name = entry.getFileName().toString();
                if (attributes.isDirectory()) {
                    folders.add(name);
                } else if (attributes.isRegularFile()) {
                    files.add(name);
                }
            }
        } catch (IOException | SecurityException failed) {
            throw new InvalidStorage("computer-folder-unreadable", "ConXist can't open this folder on this computer.");
        }
        return new Listing(folders, files);
    }

    @Override
    public void createFolder(String parent, String name) {
        try {
            Files.createDirectory(inside(parent, name));
        } catch (FileAlreadyExistsException taken) {
            throw new InvalidStorage("computer-name-taken", "That name is taken here. Pick another one.");
        } catch (IOException | SecurityException failed) {
            throw new InvalidStorage("computer-folder-unwritable", "ConXist can't make a folder here on this computer.");
        }
    }

    @Override
    public boolean exists(String folder, String name) {
        return Files.exists(inside(folder, name), NOFOLLOW);
    }

    @Override
    public void write(String folder, String name, byte[] content, boolean replace) {
        Path target = inside(folder, name);
        if (Files.isSymbolicLink(target) || Files.isDirectory(target, NOFOLLOW)) {
            throw new InvalidStorage("computer-name-taken", "That name is taken here by something else. Pick another one.");
        }
        OpenOption[] options = replace
                ? new OpenOption[] {StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE, NOFOLLOW}
                : new OpenOption[] {StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, NOFOLLOW};
        try {
            Files.write(target, content, options);
        } catch (FileAlreadyExistsException taken) {
            throw new InvalidStorage("computer-name-taken", "That name is taken here. Pick another one.");
        } catch (IOException | SecurityException failed) {
            throw new DiskFailure("ConXist couldn't write the file in this folder on this computer.", failed);
        }
    }

    /** The name as one part right inside the folder, or a refusal. */
    private static Path inside(String folder, String name) {
        Path parent = Path.of(folder);
        Path child = parent.resolve(name).normalize();
        if (!parent.equals(child.getParent())) {
            throw new InvalidStorage("computer-name-invalid", "Use a name without / or \\.");
        }
        return child;
    }
}
