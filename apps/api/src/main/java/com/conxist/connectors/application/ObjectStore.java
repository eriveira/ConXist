package com.conxist.connectors.application;

import java.time.Instant;
import java.util.List;

/**
 * An S3-compatible bucket ConXist writes files to, such as Cloudflare R2 (ADR 0033). Each call names the bucket and
 * the key it signs with; nothing is kept between calls.
 */
public interface ObjectStore {

    /** One bucket and its key. The secret is never logged or shown. */
    record Bucket(String accountId, String name, String accessKeyId, String secret) {

        @Override
        public String toString() {
            return "Bucket[" + accountId + "/" + name + "]";
        }
    }

    void put(Bucket bucket, String key, byte[] content);

    byte[] get(Bucket bucket, String key);

    /** Removes an object; one already gone is not an error. */
    void delete(Bucket bucket, String key);

    /**
     * The buckets this key can see in its account, by name (ListBuckets); the bucket's own name is not used. A key
     * made for one bucket can't list them: that fails as {@code DENIED}.
     */
    List<BucketInfo> buckets(Bucket key);

    /** Fails unless this key reaches this bucket (HeadBucket). */
    void reach(Bucket bucket);

    /** A bucket a key can see. */
    record BucketInfo(String name, Instant createdAt) {
    }

    /** True when the bucket holds an object at this key. */
    boolean exists(Bucket bucket, String key);

    /**
     * One page of what sits right under {@code prefix}: its folders (common prefixes ending in {@code /}) and files,
     * by full key, in the bucket's order; {@code next} continues it, or is null on the last page.
     */
    Listing list(Bucket bucket, String prefix, String cursor, int max);

    /** One object in a listing. */
    record Entry(String key, long size, Instant changedAt) {
    }

    record Listing(List<String> folders, List<Entry> files, String next) {

        public Listing {
            folders = List.copyOf(folders);
            files = List.copyOf(files);
        }
    }

    /** Why a call failed, in words a person can act on; never the storage's own answer. */
    final class Failure extends RuntimeException {

        public enum Reason { DENIED, BAD_KEY, NO_BUCKET, NO_FILE, UNREACHABLE, REFUSED }

        private final Reason reason;

        public Failure(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }
    }
}
