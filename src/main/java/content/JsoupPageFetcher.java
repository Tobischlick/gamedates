package content;

import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;

/**
 * Fetches pages with a descriptive User-Agent, a timeout and retries with exponential backoff.
 * <p>
 * nuLiga sits behind Akamai, which answers HTTP 403 to requests that claim to be a browser
 * (jsoup's default User-Agent is a Chrome string) but don't look like one, and to a bare tool
 * name. A User-Agent that names the tool and gives a contact URL is let through.
 */
public class JsoupPageFetcher implements PageFetcher {

    static final String USER_AGENT = "gamedates/1.0 (+https://github.com/Tobischlick/gamedates)";
    static final int TIMEOUT_MILLIS = 30_000;
    static final int MAX_ATTEMPTS = 4;
    static final Duration INITIAL_BACKOFF = Duration.ofSeconds(5);
    private static final Set<Integer> RETRYABLE_STATUS = Set.of(403, 408, 429, 500, 502, 503, 504);

    @FunctionalInterface
    interface Request {
        Document get(String url) throws IOException;
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final Request request;
    private final Sleeper sleeper;

    public JsoupPageFetcher() {
        this(JsoupPageFetcher::get, d -> Thread.sleep(d.toMillis()));
    }

    JsoupPageFetcher(Request request, Sleeper sleeper) {
        this.request = request;
        this.sleeper = sleeper;
    }

    @Override
    public Document fetch(String url) throws IOException {
        Duration backoff = INITIAL_BACKOFF;
        for (int attempt = 1; ; attempt++) {
            try {
                return request.get(url);
            } catch (IOException e) {
                if (attempt >= MAX_ATTEMPTS || !isRetryable(e)) {
                    throw e;
                }
                try {
                    sleeper.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                backoff = backoff.multipliedBy(2);
            }
        }
    }

    static boolean isRetryable(IOException e) {
        if (e instanceof HttpStatusException status) {
            return RETRYABLE_STATUS.contains(status.getStatusCode());
        }
        return true; // timeouts, connection resets and other transient I/O errors
    }

    private static Document get(String url) throws IOException {
        return Jsoup.connect(url)
                .userAgent(USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.8")
                .timeout(TIMEOUT_MILLIS)
                .get();
    }
}
