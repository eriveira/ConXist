package com.conxist.connectors.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import com.conxist.connectors.domain.ComputerPath;
import com.conxist.connectors.domain.InvalidStorage;
import com.conxist.platform.NotFound;

/**
 * "Choose where to save" on the computer ConXist runs on (ADR 0067): the folders this computer allows
 * ({@code conxist.computer.folders}, the home folder unless set), browsed one folder at a time, a new folder made in one,
 * and files a flow's Save box writes there. Every call checks the folder again on the disk, by its real path, and
 * refuses one outside the allowed folders, so a link or a typed path can't lead elsewhere. Hidden folders and files
 * never show and can't be picked. Nothing here is a workspace's own: the computer is shared by every workspace on it.
 */
public final class ComputerFolders {

    /** The most entries a folder lists; more are left out. */
    public static final int MAX_ENTRIES = 500;
    private static final List<String> HOME_PLACES = List.of("Desktop", "Documents", "Downloads");
    private static final Comparator<String> BY_NAME = String.CASE_INSENSITIVE_ORDER;

    private final ComputerDisk disk;
    private final List<String> allowed;
    private final String home;

    /**
     * @param allowed the folders people may save in, absolute; those that don't exist are left out
     * @param home    this computer's home folder, shown as {@code ~}
     */
    public ComputerFolders(ComputerDisk disk, List<String> allowed, String home) {
        this.disk = disk;
        this.home = home == null || home.isBlank() ? null : disk.realFolder(ComputerPath.folder(home)).orElse(null);
        this.allowed = allowed.stream().filter(folder -> folder != null && !folder.isBlank())
                .map(ComputerPath::folder).map(disk::realFolder).flatMap(Optional::stream).distinct().toList();
    }

    /** A place in the window's side list. */
    public record Place(String label, String path) {
    }

    public record Entry(String name, String path) {
    }

    /**
     * One folder: where it is ({@code shown} with {@code ~} for the home folder), the folder above it while that is
     * still allowed, its folders and its files' names.
     */
    public record FolderView(String path, String shown, String parent, List<Place> places, List<Entry> folders,
            List<String> files, boolean cut) {
    }

    /** Whether this computer offers any folder. */
    public boolean offered() {
        return !allowed.isEmpty();
    }

    /** A folder, or the first allowed one when none is named. */
    public FolderView folder(String rawPath) {
        String path = rawPath == null || rawPath.isBlank() ? first() : reach(rawPath);
        ComputerDisk.Listing listing = disk.list(path);
        List<Entry> folders = listing.folders().stream().filter(name -> !ComputerPath.hidden(name)).sorted(BY_NAME)
                .map(name -> new Entry(name, path + name + "/")).toList();
        List<String> files = listing.files().stream().filter(name -> !ComputerPath.hidden(name)).sorted(BY_NAME).toList();
        boolean cut = folders.size() + files.size() > MAX_ENTRIES;
        if (cut) {
            folders = folders.subList(0, Math.min(folders.size(), MAX_ENTRIES));
            files = files.subList(0, Math.max(0, MAX_ENTRIES - folders.size()));
        }
        return new FolderView(path, shown(path), parent(path), places(), folders, files, cut);
    }

    /** Makes a folder in one and opens it. */
    public FolderView create(String rawParent, String rawName) {
        String parent = reach(rawParent);
        String name = ComputerPath.name(rawName);
        if (disk.exists(parent, name)) {
            throw new InvalidStorage("computer-name-taken", "That name is taken here. Pick another one.");
        }
        disk.createFolder(parent, name);
        return folder(parent + name + "/");
    }

    /** Whether a flow can save in this folder now. */
    public boolean reachable(String rawPath) {
        try {
            reach(rawPath);
            return true;
        } catch (RuntimeException unreachable) {
            return false;
        }
    }

    /** Whether a file of that name is in the folder now. */
    public boolean taken(String rawFolder, String rawName) {
        return disk.exists(reach(rawFolder), ComputerPath.name(rawName));
    }

    /**
     * Writes a file in the folder; without {@code replace}, a taken name gets {@code (2)}, {@code (3)}… before its
     * extension. Returns where it was written, with {@code ~} for the home folder.
     */
    public String put(String rawFolder, String rawName, byte[] content, boolean replace) {
        String folder = reach(rawFolder);
        String name = ComputerPath.name(rawName);
        if (!replace) {
            name = free(folder, name);
        }
        disk.write(folder, name, content, replace);
        return shown(folder) + name;
    }

    private String free(String folder, String name) {
        String free = name;
        int dot = name.lastIndexOf('.');
        for (int count = 2; disk.exists(folder, free); count++) {
            if (count > 100) {
                throw new InvalidStorage("computer-name-taken", "Too many files of that name here. Pick another folder.");
            }
            free = dot <= 0 ? name + " (" + count + ")" : name.substring(0, dot) + " (" + count + ")" + name.substring(dot);
        }
        return free;
    }

    /** The folder's real path, once it is a folder inside an allowed one. */
    private String reach(String rawPath) {
        if (allowed.isEmpty()) {
            throw off();
        }
        String path = ComputerPath.folder(rawPath);
        String real = disk.realFolder(path).orElseThrow(() -> new InvalidStorage("computer-folder-gone",
                "ConXist can't reach this folder on this computer. Choose another location."));
        if (allowed.stream().noneMatch(root -> ComputerPath.within(real, root))
                || hiddenInside(real)) {
            throw new InvalidStorage("computer-folder-outside", "ConXist may not save in that folder. Choose another one.");
        }
        return real;
    }

    /** A real path whose part inside its allowed folder holds a hidden folder, reached through a link. */
    private boolean hiddenInside(String real) {
        String root = allowed.stream().filter(each -> ComputerPath.within(real, each))
                .max(Comparator.comparingInt(String::length)).orElseThrow();
        String inside = real.substring(root.length());
        for (String segment : inside.split("/")) {
            if (!segment.isEmpty() && ComputerPath.hidden(segment)) {
                return true;
            }
        }
        return false;
    }

    private String first() {
        if (allowed.isEmpty()) {
            throw off();
        }
        return allowed.getFirst();
    }

    private String parent(String path) {
        if (allowed.contains(path)) {
            return null;
        }
        String up = path.substring(0, path.lastIndexOf('/', path.length() - 2) + 1);
        return allowed.stream().anyMatch(root -> ComputerPath.within(up, root)) ? up : null;
    }

    /** Each allowed folder, and for the home folder its Desktop, Documents and Downloads when they are there. */
    private List<Place> places() {
        List<Place> places = new ArrayList<>();
        for (String root : allowed) {
            places.add(new Place(label(root), root));
            if (root.equals(home)) {
                HOME_PLACES.stream().map(name -> disk.realFolder(root + name + "/"))
                        .flatMap(Optional::stream).filter(real -> ComputerPath.within(real, root))
                        .forEach(real -> places.add(new Place(lastName(real), real)));
            }
        }
        return List.copyOf(places);
    }

    private String label(String root) {
        return root.equals("/") ? "/" : lastName(root);
    }

    private static String lastName(String path) {
        String trimmed = path.substring(0, path.length() - 1);
        return trimmed.substring(trimmed.lastIndexOf('/') + 1);
    }

    /** The path with {@code ~} for the home folder. */
    public String shown(String path) {
        return home != null && path.startsWith(home) ? "~/" + path.substring(home.length()) : path;
    }

    private static NotFound off() {
        return new NotFound("computer.off", "This computer offers no folder to save in.");
    }
}
