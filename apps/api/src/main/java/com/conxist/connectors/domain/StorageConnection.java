package com.conxist.connectors.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Where a workspace keeps its files (ADR 0033): one Cloudflare R2 bucket, and a folder in it, reached with an API token
 * made for that bucket. A workspace has one at a time. The secret is never here: only its last 4 characters.
 *
 * @param folder        where ConXist writes inside the bucket: empty, or segments that each end in {@code /}
 * @param secretEnding  the secret access key's last 4 characters, to tell keys apart
 */
public record StorageConnection(UUID id, UUID workspaceId, String accountId, String bucket, String folder,
        String accessKeyId, String secretEnding, Instant addedAt, Instant checkedAt) {

    /** Cloudflare account ids are 32 hexadecimal characters. */
    private static final Pattern ACCOUNT = Pattern.compile("[0-9a-fA-F]{32}");
    /** R2's bucket names: 3 to 63 lowercase letters, digits and hyphens, not starting or ending with a hyphen. */
    private static final Pattern BUCKET = Pattern.compile("[a-z0-9](?:[a-z0-9-]{1,61}[a-z0-9])");
    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9._-]{1,100}");
    private static final Pattern KEY_ID = Pattern.compile("[A-Za-z0-9]{16,128}");
    private static final int MAX_FOLDER = 200;
    private static final int MIN_SECRET = 20;
    private static final int MAX_SECRET = 200;

    public StorageConnection {
        Objects.requireNonNull(id);
        Objects.requireNonNull(workspaceId);
        Objects.requireNonNull(addedAt);
        Objects.requireNonNull(checkedAt);
    }

    /** An R2 key as a person typed it, checked: the account it belongs to, its ID and its secret. */
    public record R2Key(String accountId, String accessKeyId, String secret) {

        @Override
        public String toString() {
            return "R2Key[" + accountId + "]";
        }
    }

    /** Checks a typed key before any bucket is named (owner, 2026-11-29: the bucket is picked after the key). */
    public static R2Key r2Key(String accountId, String accessKeyId, String secret) {
        String account = trim(accountId);
        if (!ACCOUNT.matcher(account).matches()) {
            throw new InvalidStorage("account", "Paste the Account ID from your Cloudflare dashboard: 32 letters and digits.");
        }
        String key = trim(accessKeyId);
        if (!KEY_ID.matcher(key).matches()) {
            throw new InvalidStorage("key", "Paste the Access Key ID R2 gave you with the token.");
        }
        String plain = secret == null ? "" : secret.strip();
        if (plain.length() < MIN_SECRET || plain.length() > MAX_SECRET || plain.chars().anyMatch(Character::isWhitespace)) {
            throw new InvalidStorage("secret", "Paste the Secret Access Key R2 gave you with the token.");
        }
        return new R2Key(account.toLowerCase(java.util.Locale.ROOT), key, plain);
    }

    /** Checks a typed bucket name: as R2 shows it. */
    public static String bucketName(String bucket) {
        String name = trim(bucket);
        if (!BUCKET.matcher(name).matches()) {
            throw new InvalidStorage("bucket", "Type the bucket's name as R2 shows it: 3 to 63 lowercase letters, digits and hyphens.");
        }
        return name;
    }

    /** A new R2 connection from what a person typed, checked; the folder is tidied to {@code a/b/}. */
    public static StorageConnection r2(UUID id, UUID workspaceId, String accountId, String bucket, String folder,
            String accessKeyId, String secret, Instant now) {
        R2Key key = r2Key(accountId, accessKeyId, secret);
        String name = bucketName(bucket);
        return new StorageConnection(id, workspaceId, key.accountId(), name, folder(folder), key.accessKeyId(),
                key.secret().substring(key.secret().length() - 4), now, now);
    }

    /** A folder as segments ending in "/", or empty: no "..", no leading "/", no characters R2 keys trip on. */
    static String folder(String typed) {
        String folder = trim(typed);
        while (folder.startsWith("/")) {
            folder = folder.substring(1);
        }
        while (folder.endsWith("/")) {
            folder = folder.substring(0, folder.length() - 1);
        }
        if (folder.isEmpty()) {
            return "";
        }
        if (folder.length() > MAX_FOLDER) {
            throw new InvalidStorage("folder", "Keep the folder under 200 characters.");
        }
        for (String segment : folder.split("/", -1)) {
            if (!SEGMENT.matcher(segment).matches() || segment.equals(".") || segment.equals("..")) {
                throw new InvalidStorage("folder", "Use letters, digits, dots, hyphens and underscores in the folder, with / between parts.");
            }
        }
        return folder + "/";
    }

    /** The object's key in the bucket for a path ConXist made, inside this connection's folder. */
    public String objectKey(String path) {
        return folder + path;
    }

    /** The bucket and folder, as people read it: {@code acme-conxist/uploads/}. */
    public String place() {
        return bucket + "/" + folder;
    }

    public StorageConnection checked(Instant now) {
        return new StorageConnection(id, workspaceId, accountId, bucket, folder, accessKeyId, secretEnding, addedAt, now);
    }

    private static String trim(String text) {
        return text == null ? "" : text.strip();
    }
}
