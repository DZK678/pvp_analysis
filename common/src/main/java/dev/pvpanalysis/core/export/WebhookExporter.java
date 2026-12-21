package dev.pvpanalysis.core.export;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.config.ConfigManager;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.storage.StorageManager;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Fire-and-forget JSON POST. Never blocks or throws on the server thread. */
public final class WebhookExporter {
    private static final int MAX_ATTEMPTS = 3;
    private static final int MAX_IN_FLIGHT = 64;

    private final Supplier<PvpConfig> config;
    private final AtomicInteger inFlight = new AtomicInteger();
    private volatile HttpClient client;

    public WebhookExporter(Supplier<PvpConfig> config) {
        this.config = config;
    }

    public CompletableFuture<Boolean> sendFight(FightRecord record) {
        return send("fight_finished", "fight", StorageManager.GSON.toJsonTree(record));
    }

    public CompletableFuture<Boolean> sendDossier(JsonObject dossier) {
        return send("player_dossier", "dossier", dossier);
    }

    /** Completes with true when the receiver answered 2xx; false when disabled, dropped or failed. */
    private CompletableFuture<Boolean> send(String event, String key, JsonElement body) {
        PvpConfig.Webhook w = config.get().webhook;
        if (!w.enabled || w.url.isBlank()) return CompletableFuture.completedFuture(false);
        if (inFlight.incrementAndGet() > MAX_IN_FLIGHT) {
            inFlight.decrementAndGet();
            Constants.LOG.warn("Webhook is too slow, dropping {}", event);
            return CompletableFuture.completedFuture(false);
        }
        CompletableFuture<Boolean> result;
        try {
            JsonObject payload = new JsonObject();
            payload.addProperty("event", event);
            payload.addProperty("schema_version", 1);
            payload.addProperty("sent_at", System.currentTimeMillis());
            payload.add(key, body);
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(w.url))
                    .timeout(Duration.ofSeconds(w.timeoutSeconds))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(StorageManager.GSON.toJson(payload)));
            if (!w.token.isEmpty()) request.header("Authorization", "Bearer " + w.token);
            result = attempt(request.build(), 1);
        } catch (RuntimeException e) {
            // Not e.getMessage(): URI errors quote the whole URL, token included
            Constants.LOG.warn("Webhook request is invalid ({}, url {})", e.getClass().getSimpleName(),
                    ConfigManager.maskUrl(w.url));
            result = CompletableFuture.completedFuture(false);
        }
        return result.whenComplete((ok, error) -> inFlight.decrementAndGet());
    }

    /** Requests that have started and not finished yet, retries included. */
    public int inFlight() {
        return inFlight.get();
    }

    /**
     * Waits until no request is in flight, at most {@code timeout}; for server shutdown, so the last fights still
     * reach the receiver.
     *
     * @return true when everything finished in time
     */
    public boolean awaitIdle(Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (inFlight.get() > 0) {
            if (System.nanoTime() >= deadline) {
                Constants.LOG.warn("Webhook still had {} request(s) in flight at shutdown", inFlight.get());
                return false;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    private CompletableFuture<Boolean> attempt(HttpRequest request, int number) {
        return client().sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .handle((response, error) -> {
                    int status = response == null ? 0 : response.statusCode();
                    if (status >= 200 && status < 300) return CompletableFuture.completedFuture(true);
                    boolean retryable = error != null || status >= 500 || status == 429;
                    if (!retryable || number >= MAX_ATTEMPTS) {
                        Constants.LOG.warn("Webhook failed: {}", error != null ? error.toString() : "HTTP " + status);
                        return CompletableFuture.completedFuture(false);
                    }
                    return CompletableFuture.supplyAsync(() -> null,
                                    CompletableFuture.delayedExecutor(2L * number, TimeUnit.SECONDS))
                            .thenCompose(x -> attempt(request, number + 1));
                })
                .thenCompose(f -> f);
    }

    private synchronized HttpClient client() {
        if (client == null) client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        return client;
    }
}
