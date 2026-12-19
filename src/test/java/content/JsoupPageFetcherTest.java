package content;

import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JsoupPageFetcherTest {

    private static final String URL = "https://example.org/page";
    private static final Document DOC = Jsoup.parse("<html><body>ok</body></html>");

    private final List<Duration> sleeps = new ArrayList<>();

    private JsoupPageFetcher fetcherFailing(int failures, IOException error) {
        int[] calls = {0};
        return new JsoupPageFetcher(url -> {
            if (calls[0]++ < failures) {
                throw error;
            }
            return DOC;
        }, sleeps::add);
    }

    private static HttpStatusException status(int code) {
        return new HttpStatusException("HTTP error", code, URL);
    }

    @Test
    void returnsDocumentWithoutRetryOnSuccess() throws IOException {
        assertThat(fetcherFailing(0, status(403)).fetch(URL)).isSameAs(DOC);
        assertThat(sleeps).isEmpty();
    }

    @Test
    void retries403WithExponentialBackoff() throws IOException {
        assertThat(fetcherFailing(2, status(403)).fetch(URL)).isSameAs(DOC);
        assertThat(sleeps).containsExactly(Duration.ofSeconds(5), Duration.ofSeconds(10));
    }

    @Test
    void retriesTransientIoErrors() throws IOException {
        assertThat(fetcherFailing(1, new SocketTimeoutException("timeout")).fetch(URL)).isSameAs(DOC);
        assertThat(sleeps).hasSize(1);
    }

    @Test
    void givesUpAfterMaxAttempts() {
        assertThatThrownBy(() -> fetcherFailing(Integer.MAX_VALUE, status(429)).fetch(URL))
                .isInstanceOf(HttpStatusException.class);
        assertThat(sleeps).hasSize(JsoupPageFetcher.MAX_ATTEMPTS - 1);
    }

    @Test
    void doesNotRetryNonRetryableStatus() {
        assertThatThrownBy(() -> fetcherFailing(1, status(404)).fetch(URL))
                .isInstanceOf(HttpStatusException.class);
        assertThat(sleeps).isEmpty();
    }
}
