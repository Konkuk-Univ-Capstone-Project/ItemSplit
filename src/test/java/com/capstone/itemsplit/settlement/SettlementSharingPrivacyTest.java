package com.capstone.itemsplit.settlement;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.assertThat;

/** Real servlet decoding must not bypass privacy headers, including error responses. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SettlementSharingPrivacyTest {
    @LocalServerPort int port;
    private final HttpClient client = HttpClient.newHttpClient();

    @ParameterizedTest
    @CsvSource({
        "GET, /%61pi/shared/settlements/invalid, 404",
        "GET, /api/%73hared/settlements/invalid, 404",
        "GET, /%61pi/shared/rooms/invalid/settlements, 400",
        "POST, /%61pi/rooms/1/share-token, 401",
        "POST, /api/rooms/1/settlement-snapshots/1/%73hare-token, 401"
    })
    void encodedSharePathsRetainPrivacyHeaders(String method, String path, int status) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .method(method, HttpRequest.BodyPublishers.noBody()).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Referrer-Policy")).contains("no-referrer");
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
    }
}
