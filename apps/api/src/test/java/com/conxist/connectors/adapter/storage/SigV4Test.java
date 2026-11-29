package com.conxist.connectors.adapter.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class SigV4Test {

    private static final String EMPTY = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    @Test
    void signs_aws_published_example_get_object() {
        String authorization = SigV4.authorization("GET", "/test.txt", Map.of(
                "Host", "examplebucket.s3.amazonaws.com", "Range", "bytes=0-9",
                "x-amz-content-sha256", EMPTY, "x-amz-date", "20130524T000000Z"), EMPTY,
                "20130524T000000Z", "us-east-1", "AKIAIOSFODNN7EXAMPLE", "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY");

        assertThat(authorization).isEqualTo("AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request, "
                + "SignedHeaders=host;range;x-amz-content-sha256;x-amz-date, "
                + "Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41");
    }

    @Test
    void signs_aws_published_example_list_objects_with_its_query() {
        String query = SigV4.canonicalQuery(new java.util.LinkedHashMap<>(Map.of("prefix", "J", "max-keys", "2")));
        assertThat(query).isEqualTo("max-keys=2&prefix=J");

        String authorization = SigV4.authorization("GET", "/", query, Map.of(
                "Host", "examplebucket.s3.amazonaws.com", "x-amz-content-sha256", EMPTY, "x-amz-date", "20130524T000000Z"),
                EMPTY, "20130524T000000Z", "us-east-1", "AKIAIOSFODNN7EXAMPLE", "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY");

        assertThat(authorization).endsWith("SignedHeaders=host;x-amz-content-sha256;x-amz-date, "
                + "Signature=34b48302e7b5fa45bde8084f4b7868a86f0a534bc59db6670ed5711ef69dc6f7");
    }

    @Test
    void a_query_encodes_slashes_and_spaces_and_leaves_out_empty_parameters() {
        java.util.Map<String, String> parameters = new java.util.HashMap<>();
        parameters.put("prefix", "uploads/a b/");
        parameters.put("delimiter", "/");
        parameters.put("continuation-token", null);
        assertThat(SigV4.canonicalQuery(parameters)).isEqualTo("delimiter=%2F&prefix=uploads%2Fa%20b%2F");
    }

    @Test
    void encodes_a_path_but_keeps_its_slashes() {
        assertThat(SigV4.encodePath("/bucket/a b/ü~x.txt")).isEqualTo("/bucket/a%20b/%C3%BC~x.txt");
    }
}
