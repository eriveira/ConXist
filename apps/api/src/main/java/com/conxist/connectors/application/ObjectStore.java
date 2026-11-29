package com.conxist.connectors.application;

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

    /** Why a call failed, in words a person can act on; never the storage's own answer. */
    final class Failure extends RuntimeException {

        public enum Reason { DENIED, NO_BUCKET, UNREACHABLE, REFUSED }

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
