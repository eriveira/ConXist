package com.conxist.capture.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.capture.application.RecordingPicks.Pick;
import com.conxist.capture.domain.CapturedDocument;
import com.conxist.capture.application.PlaudTeam.Transcript;
import com.conxist.capture.domain.MeetingText.Line;
import com.conxist.capture.domain.PlaudAccountConnection;
import com.conxist.capture.domain.PlaudTeamConnection;
import com.conxist.capture.domain.RejectedDocument;
import com.conxist.sources.Provider;
import com.conxist.sources.SourceCatalog;
import com.conxist.sources.SourceSummary;

/** Network-free stand-ins for the capture ports. */
final class CaptureFakes {

    private CaptureFakes() {
    }

    static final class Sources implements SourceCatalog {
        private final Map<UUID, SourceSummary> byId = new HashMap<>();

        SourceSummary add(Provider provider, String accountLabel) {
            SourceSummary source = new SourceSummary(UUID.randomUUID(), provider.category(), provider,
                    provider.displayName(), accountLabel, Instant.EPOCH);
            byId.put(source.id(), source);
            return source;
        }

        @Override
        public List<SourceSummary> list() {
            return List.copyOf(byId.values());
        }

        @Override
        public Optional<SourceSummary> find(UUID sourceId) {
            return Optional.ofNullable(byId.get(sourceId));
        }
    }

    /** Treats the content as UTF-8 text; the media type is whatever the test set. */
    static final class Extractor implements TextExtractor {
        String mediaType = "text/plain";
        boolean unreadable;

        @Override
        public String detectMediaType(byte[] content, String fileName) {
            return mediaType;
        }

        @Override
        public String extractText(byte[] content, String mediaType) {
            if (unreadable) {
                throw new RejectedDocument("unreadable", "We could not read the text in this file.");
            }
            return new String(content, StandardCharsets.UTF_8);
        }
    }

    static final class Files implements FileStore {
        final java.util.Map<String, byte[]> stored = new java.util.LinkedHashMap<>();
        private int next;

        @Override
        public String store(UUID workspaceId, UUID sourceId, byte[] content) {
            String key = workspaceId + "/" + sourceId + "/" + ++next;
            stored.put(key, content);
            return key;
        }

        boolean deleteFails;

        @Override
        public void delete(String key) {
            if (deleteFails) {
                throw new IllegalStateException("disk unavailable");
            }
            stored.remove(key);
        }

        @Override
        public void deleteWorkspace(UUID workspaceId) {
            stored.keySet().removeIf(key -> key.startsWith(workspaceId + "/"));
        }
    }

    static final class Documents implements CapturedDocumentRepository {
        final List<CapturedDocument> saved = new ArrayList<>();
        /** Source id + origin reference of recordings a person deleted and kept out. */
        final java.util.Set<String> keptOut = new java.util.HashSet<>();
        boolean failing;

        @Override
        public boolean saveIfNew(CapturedDocument document) {
            if (failing) {
                throw new IllegalStateException("database unavailable");
            }
            boolean known = keptOut.contains(document.sourceId() + "/" + document.originReference())
                    || saved.stream().anyMatch(d -> d.sourceId().equals(document.sourceId())
                    && d.originReference().equals(document.originReference()));
            if (!known) {
                saved.add(document);
            }
            return !known;
        }

        @Override
        public boolean exists(UUID workspaceId, UUID sourceId, String originReference) {
            return keptOut.contains(sourceId + "/" + originReference)
                    || saved.stream().anyMatch(d -> d.workspaceId().equals(workspaceId)
                    && d.sourceId().equals(sourceId) && d.originReference().equals(originReference));
        }

        @Override
        public boolean delete(CapturedDocument document, boolean keepOut, Instant deletedAt) {
            if (keepOut) {
                keptOut.add(document.sourceId() + "/" + document.originReference());
            }
            return saved.removeIf(d -> d.id().equals(document.id()));
        }

        /** The document as imported, by id, kept from its first edit until it is restored. */
        final java.util.Map<UUID, CapturedDocument> originals = new java.util.HashMap<>();

        @Override
        public boolean saveEdit(CapturedDocument before, com.conxist.capture.domain.DocumentTitle title, String text,
                Instant editedAt) {
            int at = indexOf(before);
            if (at < 0 || !java.util.Objects.equals(saved.get(at).editedAt(), before.editedAt())) {
                return false;
            }
            CapturedDocument now = saved.get(at);
            originals.putIfAbsent(now.id(), now);
            saved.set(at, new CapturedDocument(now.id(), now.workspaceId(), now.sourceId(), title, now.mediaType(),
                    now.sizeBytes(), text, now.origin(), now.originReference(), now.capturedAt(), editedAt));
            return true;
        }

        @Override
        public Optional<CapturedDocument> restore(CapturedDocument before) {
            int at = indexOf(before);
            if (at < 0 || before.editedAt() == null || !before.editedAt().equals(saved.get(at).editedAt())) {
                return Optional.empty();
            }
            CapturedDocument original = originals.remove(before.id());
            saved.set(at, original);
            return Optional.of(original);
        }

        private int indexOf(CapturedDocument document) {
            for (int at = 0; at < saved.size(); at++) {
                CapturedDocument d = saved.get(at);
                if (d.id().equals(document.id()) && d.workspaceId().equals(document.workspaceId())
                        && d.sourceId().equals(document.sourceId())) {
                    return at;
                }
            }
            return -1;
        }

        @Override
        public java.util.Map<String, Known> known(UUID workspaceId, java.util.Collection<String> references) {
            java.util.Map<String, Known> known = new java.util.HashMap<>();
            for (String reference : references) {
                if (saved.stream().anyMatch(d -> d.workspaceId().equals(workspaceId)
                        && d.originReference().equals(reference))) {
                    known.put(reference, Known.HELD);
                } else if (keptOut.stream().anyMatch(key -> key.endsWith("/" + reference))) {
                    known.put(reference, Known.DELETED);
                }
            }
            return known;
        }

        @Override
        public List<CapturedDocument> findBySource(UUID workspaceId, UUID sourceId) {
            return saved.stream().filter(d -> d.workspaceId().equals(workspaceId) && d.sourceId().equals(sourceId))
                    .toList();
        }

        @Override
        public Map<String, Stored> uploadsByReference(UUID workspaceId, java.util.Collection<String> references) {
            Map<String, Stored> found = new HashMap<>();
            saved.stream().filter(d -> d.workspaceId().equals(workspaceId) && d.origin() == com.conxist.capture.DocumentOrigin.UPLOAD
                    && references.contains(d.originReference()))
                    .forEach(d -> found.put(d.originReference(), new Stored(d.id(), d.sourceId(), d.title().value())));
            return found;
        }

        @Override
        public Optional<CapturedDocument> findByReference(UUID workspaceId, UUID sourceId, String reference) {
            return saved.stream().filter(d -> d.workspaceId().equals(workspaceId) && d.sourceId().equals(sourceId)
                    && d.originReference().equals(reference)).findFirst();
        }

        @Override
        public void keepOut(UUID workspaceId, UUID sourceId, String reference, Instant at) {
            keptOut.add(sourceId + "/" + reference);
        }

        @Override
        public void letIn(UUID workspaceId, UUID sourceId, String reference) {
            keptOut.remove(sourceId + "/" + reference);
        }

        @Override
        public void letAllIn(UUID workspaceId, UUID sourceId) {
            keptOut.removeIf(key -> key.startsWith(sourceId + "/"));
        }

        @Override
        public Optional<CapturedDocument> find(UUID workspaceId, UUID sourceId, UUID documentId) {
            return findBySource(workspaceId, sourceId).stream().filter(d -> d.id().equals(documentId)).findFirst();
        }
    }

    /** The import history, in memory, newest last. */
    static final class Folders implements ReadingFolderRepository {
        final List<Folder> saved = new ArrayList<>();

        @Override
        public Optional<Folder> byFolder(UUID workspaceId, String folder) {
            return saved.stream().filter(f -> f.workspaceId().equals(workspaceId) && f.folder().equals(folder)).findFirst();
        }

        @Override
        public Optional<Folder> bySource(UUID workspaceId, UUID sourceId) {
            return saved.stream().filter(f -> f.workspaceId().equals(workspaceId) && f.sourceId().equals(sourceId)).findFirst();
        }

        @Override
        public List<Folder> byFolders(UUID workspaceId, java.util.Collection<String> folders) {
            return saved.stream().filter(f -> f.workspaceId().equals(workspaceId) && folders.contains(f.folder())).toList();
        }

        @Override
        public List<Folder> reading(UUID workspaceId) {
            return saved.stream().filter(f -> f.workspaceId().equals(workspaceId) && f.reading())
                    .sorted(java.util.Comparator.comparing(Folder::folder)).toList();
        }

        @Override
        public void save(Folder folder, Instant at) {
            saved.removeIf(f -> f.sourceId().equals(folder.sourceId()));
            saved.add(folder);
        }

        @Override
        public void saveIfNew(Folder folder, Instant at) {
            if (saved.stream().noneMatch(f -> f.sourceId().equals(folder.sourceId()) || (f.workspaceId().equals(folder.workspaceId())
                    && f.folder().equals(folder.folder())))) {
                saved.add(folder);
            }
        }
    }

    static final class History implements SyncHistory {
        final List<SyncRun> runs = new ArrayList<>();
        Instant forgotBefore;
        boolean broken;

        @Override
        public void record(SyncRun run) {
            if (broken) throw new IllegalStateException("history store down");
            runs.add(run);
        }

        @Override
        public List<SyncRun> recent(UUID workspaceId, UUID sourceId, boolean changesOnly, int limit) {
            return runs.reversed().stream()
                    .filter(r -> r.workspaceId().equals(workspaceId) && r.sourceId().equals(sourceId))
                    .filter(r -> !changesOnly || r.outcome() != Outcome.UP_TO_DATE)
                    .limit(limit)
                    .toList();
        }

        @Override
        public void forgetBefore(UUID workspaceId, Instant before) {
            if (broken) throw new IllegalStateException("history store down");
            forgotBefore = before;
            runs.removeIf(r -> r.workspaceId().equals(workspaceId) && r.startedAt().isBefore(before));
        }
    }

    static final class Keys implements RecorderKeys {
        final List<String> created = new ArrayList<>();

        @Override
        public PublicKey create(UUID workspaceId) {
            String keyId = "cx-" + String.format("%016x", created.size() + 1);
            created.add(keyId);
            return new PublicKey(keyId, "-----BEGIN PUBLIC KEY-----\nfake\n-----END PUBLIC KEY-----\n");
        }

        @Override
        public boolean exists(UUID workspaceId, String keyId) {
            return created.contains(keyId);
        }
    }

    static final class Connections implements PlaudTeamConnections {
        final Map<UUID, PlaudTeamConnection> bySource = new HashMap<>();

        @Override
        public void save(PlaudTeamConnection connection) {
            bySource.put(connection.sourceId(), connection);
        }

        @Override
        public Optional<PlaudTeamConnection> find(UUID workspaceId, UUID sourceId) {
            return Optional.ofNullable(bySource.get(sourceId)).filter(c -> c.workspaceId().equals(workspaceId));
        }

        @Override
        public List<PlaudTeamConnection> findAll(UUID workspaceId) {
            return bySource.values().stream().filter(c -> c.workspaceId().equals(workspaceId)).toList();
        }
    }

    static final class AccountConnections implements PlaudAccountConnections {
        final Map<UUID, PlaudAccountConnection> bySource = new HashMap<>();

        @Override
        public boolean add(PlaudAccountConnection connection) {
            return bySource.putIfAbsent(connection.sourceId(), connection) == null;
        }

        @Override
        public void save(PlaudAccountConnection connection) {
            bySource.put(connection.sourceId(), connection);
        }

        @Override
        public Optional<PlaudAccountConnection> find(UUID workspaceId, UUID sourceId) {
            return Optional.ofNullable(bySource.get(sourceId)).filter(c -> c.workspaceId().equals(workspaceId));
        }

        @Override
        public List<PlaudAccountConnection> findAll(UUID workspaceId) {
            return bySource.values().stream().filter(c -> c.workspaceId().equals(workspaceId)).toList();
        }
    }

    static final class Picks implements RecordingPicks {
        final Map<String, Pick> byFile = new java.util.LinkedHashMap<>();
        final Map<String, Instant> tried = new HashMap<>();
        final Map<String, Instant> pickedAt = new HashMap<>();

        @Override
        public void add(UUID workspaceId, UUID sourceId, java.util.Collection<Pick> picks, Instant at) {
            picks.forEach(pick -> {
                byFile.putIfAbsent(sourceId + "/" + pick.fileId(), pick);
                pickedAt.putIfAbsent(sourceId + "/" + pick.fileId(), at);
            });
        }

        @Override
        public int giveUp(UUID sourceId, Instant pickedBefore) {
            List<String> gone = byFile.keySet().stream()
                    .filter(k -> k.startsWith(sourceId + "/") && tried.containsKey(k)
                            && pickedAt.get(k).isBefore(pickedBefore))
                    .toList();
            gone.forEach(byFile::remove);
            return gone.size();
        }

        @Override
        public List<Pick> next(UUID sourceId, int limit) {
            return byFile.entrySet().stream()
                    .filter(e -> e.getKey().startsWith(sourceId + "/"))
                    .sorted(java.util.Comparator.<Map.Entry<String, Pick>, Instant>comparing(
                                    e -> tried.getOrDefault(e.getKey(), Instant.MIN))
                            .thenComparing(e -> e.getValue().recordedAt(), java.util.Comparator.reverseOrder()))
                    .limit(limit)
                    .map(Map.Entry::getValue)
                    .toList();
        }

        @Override
        public void remove(UUID sourceId, String fileId) {
            byFile.remove(sourceId + "/" + fileId);
        }

        @Override
        public void tried(UUID sourceId, String fileId, Instant at) {
            tried.put(sourceId + "/" + fileId, at);
        }

        @Override
        public int count(UUID sourceId) {
            return (int) byFile.keySet().stream().filter(k -> k.startsWith(sourceId + "/")).count();
        }
    }

    /** A person's Plaud account: sign-ins that finish when told, and recordings listed by date in pages of 2. */
    static final class Account implements PlaudAccounts {
        static final int PAGE_SIZE = 2;
        final Map<UUID, SignIn> signIns = new HashMap<>();
        final Map<UUID, UUID> attached = new HashMap<>();
        final List<AccountFile> files = new ArrayList<>();
        final Map<String, Transcript> transcripts = new HashMap<>();
        final List<LocalDate> datesAsked = new ArrayList<>();
        boolean signedOut;
        boolean down;
        /** The workspace every waiting sign-in was started for; none = unknown states. */
        UUID waitingFor;
        int transcriptCalls;
        int listCalls;

        AccountFile record(String id, String title, Instant recordedAt, boolean transcribed) {
            AccountFile file = new AccountFile(id, title, recordedAt);
            files.add(file);
            if (transcribed) {
                transcripts.put(id, new Transcript(null, List.of(new Line("Alex", 0, "Text of " + title))));
            }
            return file;
        }

        UUID signedIn(String label) {
            return signedIn(label, keyOf(label));
        }

        static String keyOf(String label) {
            return "key:" + label;
        }

        UUID signedIn(String label, String key) {
            UUID id = UUID.randomUUID();
            signIns.put(id, new SignIn(id, SignInStatus.SIGNED_IN, label, key));
            return id;
        }

        /** The workspace's Plaud connections, and the account each signs in as (null when signed out). */
        final Map<UUID, String> connections = new java.util.LinkedHashMap<>();

        @Override
        public List<ConnectedAccount> connectedAccounts(UUID workspaceId) {
            return connections.entrySet().stream().map(each -> each.getValue() == null
                    ? new ConnectedAccount(each.getKey(), "Plaud", ConnectedState.SIGNED_OUT, null, null)
                    : new ConnectedAccount(each.getKey(), "Plaud", ConnectedState.READY, each.getValue(),
                            keyOf(each.getValue()))).toList();
        }

        @Override
        public ConnectedAccount connectedAccount(UUID workspaceId, UUID connectionId) {
            if (down) {
                throw new Unavailable("down");
            }
            String label = connections.get(connectionId);
            if (label == null) {
                throw new AccessDenied("signed out or gone");
            }
            return new ConnectedAccount(connectionId, "Plaud", ConnectedState.READY, label, keyOf(label));
        }

        @Override
        public SignIn borrow(UUID workspaceId, ConnectedAccount account) {
            return signIns.get(signedIn(account.accountLabel(), account.accountKey()));
        }

        @Override
        public SignInStart startSignIn(UUID workspaceId) {
            if (down) {
                throw new Unavailable("down");
            }
            UUID id = UUID.randomUUID();
            signIns.put(id, new SignIn(id, SignInStatus.WAITING, null, null));
            return new SignInStart(id, java.net.URI.create("https://plaud.test/authorize?state=" + id));
        }

        @Override
        public Optional<UUID> waitingWorkspace(String state) {
            return Optional.ofNullable(waitingFor);
        }

        @Override
        public void finishSignIn(String state, String code, String error) {
            UUID id = UUID.fromString(state);
            signIns.put(id, error == null ? new SignIn(id, SignInStatus.SIGNED_IN, "alex@acme.test", keyOf("alex@acme.test"))
                    : new SignIn(id, SignInStatus.CANCELLED, null, null));
        }

        @Override
        public Optional<SignIn> signIn(UUID workspaceId, UUID signInId) {
            return Optional.ofNullable(signIns.get(signInId));
        }

        @Override
        public void attach(UUID workspaceId, UUID signInId, UUID sourceId) {
            signIns.remove(signInId);
            attached.put(sourceId, signInId);
        }

        private void check() {
            if (down) {
                throw new Unavailable("down");
            }
            if (signedOut) {
                throw new AccessDenied("signed out");
            }
        }

        @Override
        public FilePage files(UUID sourceId, LocalDate from, LocalDate to, int page) {
            check();
            datesAsked.add(from);
            List<AccountFile> matching = inRange(from, to);
            int start = Math.min(matching.size(), (page - 1) * PAGE_SIZE);
            int end = Math.min(matching.size(), page * PAGE_SIZE);
            return new FilePage(matching.subList(start, end), end - start == PAGE_SIZE);
        }

        @Override
        public RecentFiles recentFiles(UUID workspaceId, UUID signInId, DateRange dates) {
            LocalDate from = dates.from();
            LocalDate to = dates.to();
            int max = MAX_RECENT_FILES;
            check();
            listCalls++;
            SignIn signIn = signIns.get(signInId);
            if (signIn == null || signIn.status() != SignInStatus.SIGNED_IN) {
                throw new AccessDenied("no such sign-in");
            }
            List<AccountFile> matching = inRange(from, to);
            return new RecentFiles(matching.subList(0, Math.min(max, matching.size())), matching.size() > max);
        }

        private List<AccountFile> inRange(LocalDate from, LocalDate to) {
            return files.stream()
                    .filter(f -> from == null || f.recordedAt() != null)
                    .filter(f -> from == null
                            || !LocalDate.ofInstant(f.recordedAt(), java.time.ZoneOffset.UTC).isBefore(from))
                    .filter(f -> to == null || f.recordedAt() != null)
                    .filter(f -> to == null
                            || !LocalDate.ofInstant(f.recordedAt(), java.time.ZoneOffset.UTC).isAfter(to))
                    .sorted(java.util.Comparator.comparing(AccountFile::recordedAt,
                            java.util.Comparator.nullsFirst(java.util.Comparator.<Instant>naturalOrder())).reversed())
                    .toList();
        }

        @Override
        public Optional<Transcript> transcript(UUID sourceId, String fileId) {
            check();
            transcriptCalls++;
            return Optional.ofNullable(transcripts.get(fileId));
        }

        @Override
        public List<String> notes(UUID sourceId, String fileId) {
            check();
            return List.of("Notes of " + fileId);
        }
    }

    /** A Plaud Team with a change feed served in pages of {@code pageSize}. */
    static final class Plaud implements PlaudTeam {
        static final String CLIENT_ID = "client_acme";
        final List<TeamFile> feed = new ArrayList<>();
        final Map<String, Transcript> transcripts = new HashMap<>();
        final Map<String, List<String>> summaries = new HashMap<>();
        final List<String> checkpointsAsked = new ArrayList<>();
        int pageSize = 2;
        int transcriptCalls;
        boolean denying;
        boolean down;
        boolean checkpointExpired;
        /** After a checkpoint expires, refuse the key on the re-read from the start. */
        boolean denyAfterExpiry;
        /** Fails the way an unexpected bug would, not like Plaud refusing. */
        boolean broken;
        /** Says there is more but never moves the cursor. */
        boolean stuckCursor;

        TeamFile record(String id, String title, Instant recordedAt) {
            TeamFile file = new TeamFile(id, title, false, recordedAt, true, true);
            feed.add(file);
            transcripts.put(id, new Transcript("en", List.of(new Line("Speaker 1", 1_000, "Text of " + title))));
            summaries.put(id, List.of("Summary of " + title));
            return file;
        }

        private void check(Credential credential) {
            if (down) {
                throw new Unavailable("down");
            }
            if (broken) {
                throw new IllegalStateException("broken");
            }
            if (denying || !CLIENT_ID.equals(credential.clientId())) {
                throw new AccessDenied("invalid_client");
            }
        }

        @Override
        public String teamName(Credential credential) {
            check(credential);
            return "Acme Engineering";
        }

        /** The checkpoint is the number of files already delivered; the cursor is the offset within this run. */
        @Override
        public ChangePage changes(Credential credential, String checkpoint, String cursor) {
            check(credential);
            checkpointsAsked.add(checkpoint);
            if (checkpointExpired && checkpoint != null) {
                checkpointExpired = false;
                denying = denyAfterExpiry;
                throw new CheckpointExpired();
            }
            if (stuckCursor) {
                return new ChangePage(List.of(), cursor == null ? "0" : cursor, null, true);
            }
            int start = (checkpoint == null ? 0 : Integer.parseInt(checkpoint)) + (cursor == null ? 0 : Integer.parseInt(cursor));
            int end = Math.min(feed.size(), start + pageSize);
            boolean more = end < feed.size();
            int base = checkpoint == null ? 0 : Integer.parseInt(checkpoint);
            return new ChangePage(List.copyOf(feed.subList(start, end)), more ? String.valueOf(end - base) : null,
                    more ? null : String.valueOf(end), more);
        }

        @Override
        public Optional<Transcript> transcript(Credential credential, String fileId) {
            check(credential);
            transcriptCalls++;
            return Optional.ofNullable(transcripts.get(fileId));
        }

        @Override
        public List<String> summaries(Credential credential, String fileId) {
            check(credential);
            return summaries.getOrDefault(fileId, List.of());
        }
    }
}
