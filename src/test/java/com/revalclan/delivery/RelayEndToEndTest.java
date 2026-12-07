package com.revalclan.delivery;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.revalclan.util.PluginVersion;
import com.revalclan.util.WebhookService;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;
import net.runelite.client.util.Filepath;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Plugin 2.0 outbox against the real NightLegion relay, worker, ranks database
 * and scoring (the bot repo's local fixture; no Discord, no real tokens).
 * Skipped unless NIGHTLEGION_RELAY_URL is set; see docs/TESTING.md.
 */
public class RelayEndToEndTest {
	private static final long HASH = 9223372036854775700L;
	private static final String RSN = "Current RSN";
	private static final MediaType JSON = MediaType.parse("application/json");

	@Rule public TemporaryFolder temporary = new TemporaryFolder();

	private final Gson gson = new Gson();
	private final AtomicLong now = new AtomicLong(System.currentTimeMillis());
	private final AtomicBoolean dropNextRequest = new AtomicBoolean();
	private final List<String> wire = Collections.synchronizedList(new ArrayList<>());
	private HttpUrl relay;
	private String token;
	private OkHttpClient http;
	private DeliveryOutbox outbox;
	private SyncHealth health;

	@Before
	public void setUp() throws Exception {
		String url = System.getenv("NIGHTLEGION_RELAY_URL");
		assumeTrue("Set NIGHTLEGION_RELAY_URL to run against a local relay fixture", url != null && !url.isEmpty());
		relay = HttpUrl.parse(url);
		token = System.getenv().getOrDefault("NIGHTLEGION_RELAY_TOKEN", "fixture-token-99");

		http = new OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).retryOnConnectionFailure(false)
			.addInterceptor(chain -> {
				if (dropNextRequest.getAndSet(false)) throw new IOException("simulated network drop");
				Request original = chain.request();
				HttpUrl target = relay.newBuilder().encodedPath(original.url().encodedPath()).build();
				return chain.proceed(original.newBuilder().url(target)
					.header("X-NightLegion-Token", token)
					.header("X-NightLegion-Account-Hash", Long.toString(HASH))
					.header("X-NightLegion-RSN", RSN).build());
			}).build();

		health = new SyncHealth();
		WebhookService webhook = new WebhookService();
		inject(webhook, "httpClient", http);
		inject(webhook, "gson", gson);
		inject(webhook, "health", health);
		DeliveryOutbox.Transport recording = (payload, shot, done) -> {
			wire.add(payload);
			webhook.send(payload, shot, done);
		};

		Path root = temporary.getRoot().toPath();
		Constructor<Filepath> constructor = Filepath.class.getDeclaredConstructor(Path.class, Path.class);
		constructor.setAccessible(true);
		outbox = new DeliveryOutbox(gson, health, ForkJoinPool.commonPool());
		outbox.setClock(now::get);
		outbox.useTransport(recording);
		outbox.start(constructor.newInstance(root, root));
	}

	@After
	public void tearDown() {
		if (outbox != null) outbox.stop();
		if (http != null) http.dispatcher().executorService().shutdownNow();
	}

	@Test
	public void dropRetryStoreReplayAndHealthAgainstTheRealRelay() throws Exception {
		Map<String, Object> loot = new HashMap<>();
		loot.put("eventType", "LOOT");
		loot.put("eventTimestamp", now.get());
		loot.put("accountHash", HASH);
		loot.put("username", RSN);
		loot.put("world", 302);
		Map<String, Object> item = new HashMap<>();
		item.put("id", 27279);
		item.put("name", "Thread of elidinis");
		item.put("quantity", 1);
		item.put("gePrice", 0);
		loot.put("items", Collections.singletonList(item));

		// 1. Network drops on the first attempt: the event must wait on disk.
		dropNextRequest.set(true);
		outbox.submit("LOOT", HASH, loot, null);
		await(() -> health.snapshot().state == SyncHealth.State.RETRYING, "drop recorded");
		assertEquals(1, health.snapshot().pending);

		// 2. Backoff elapses, the relay is reachable: the retry is stored.
		now.addAndGet(DeliveryOutbox.MAX_BACKOFF_MS);
		await(() -> {
			outbox.onTick(HASH, true);
			return health.snapshot().pending == 0 && health.snapshot().state == SyncHealth.State.CONNECTED;
		}, "retry delivered");
		assertEquals(2, wire.size());
		assertEquals(wire.get(0), wire.get(1));

		// 3. The response was "lost": replaying the same bytes must not score again.
		JsonObject replay = post("/reval-webhook", wire.get(1));
		assertTrue("relay must flag the replay as duplicate: " + replay, replay.get("duplicate").getAsBoolean());
		assertEquals(0, replay.getAsJsonArray("awards").size());

		// 4. The aggregate health feed sees this build and both outcomes, nothing identifying.
		Response response = http.newCall(new Request.Builder().url(relay.resolve("/public/plugin-health"))
			.header("User-Agent", PluginVersion.userAgent()).build()).execute();
		String body = response.body().string();
		assertEquals(body, 200, response.code());
		JsonObject data = gson.fromJson(body, JsonObject.class).getAsJsonObject("data");
		assertTrue(body, data.get("available").getAsBoolean());
		assertTrue(body, data.getAsJsonObject("events48h").get("accepted").getAsInt() >= 1);
		assertTrue(body, data.getAsJsonObject("events48h").get("duplicate").getAsInt() >= 1);
		assertTrue(body, data.get("activeCharacters7d").getAsInt() >= 1);
		assertFalse("no account hashes in the public feed", body.contains(Long.toString(HASH)));
		assertFalse("no RSNs in the public feed", body.contains(RSN));
	}

	@Test
	public void backlogDrainsThroughTheRealBatchEndpointWithoutDoubleScoring() throws Exception {
		WebhookService webhook = new WebhookService();
		inject(webhook, "httpClient", http);
		inject(webhook, "gson", gson);
		inject(webhook, "health", health);
		List<String> batches = Collections.synchronizedList(new ArrayList<>());
		outbox.useTransport(new DeliveryOutbox.Transport() {
			@Override
			public void send(String payload, byte[] shot, DeliveryOutbox.Callback done) {
				wire.add(payload);
				done.done(503, null, null); // relay "down" while the backlog builds
			}

			@Override
			public void sendBatch(String batch, DeliveryOutbox.BatchCallback done) {
				batches.add(batch);
				webhook.sendBatch(batch, done);
			}
		});
		for (int i = 0; i < 3; i++) {
			Map<String, Object> pet = new HashMap<>();
			pet.put("eventType", "PET");
			pet.put("eventTimestamp", now.get() + i);
			pet.put("accountHash", HASH);
			pet.put("username", RSN);
			pet.put("petName", "Olmlet");
			pet.put("obtained", true);
			outbox.submit("PET", HASH, pet, null);
			await(() -> health.snapshot().pending >= 1, "queued");
			now.addAndGet(DeliveryOutbox.SEND_SPACING_MS);
		}
		await(() -> health.snapshot().pending == 3, "backlog of three");
		now.addAndGet(DeliveryOutbox.MAX_BACKOFF_MS * 2);
		await(() -> {
			outbox.onTick(HASH, true);
			return health.snapshot().pending == 0;
		}, "batch drained");
		assertEquals(1, batches.size());

		// The whole batch is replayed (lost response): every event is a duplicate.
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
			gzip.write(batches.get(0).getBytes(StandardCharsets.UTF_8));
		}
		Request request = new Request.Builder().url(relay.resolve("/reval-webhook/batch"))
			.header("Content-Encoding", "gzip").post(RequestBody.create(JSON, bytes.toByteArray())).build();
		try (Response response = http.newCall(request).execute()) {
			String body = response.body().string();
			assertEquals(body, 200, response.code());
			JsonObject data = gson.fromJson(body, JsonObject.class).getAsJsonObject("data");
			for (int i = 0; i < 3; i++) {
				assertTrue(body, data.getAsJsonArray("results").get(i).getAsJsonObject().get("duplicate").getAsBoolean());
			}
		}
	}

	private JsonObject post(String path, String json) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
			gzip.write(json.getBytes(StandardCharsets.UTF_8));
		}
		Request request = new Request.Builder().url(relay.resolve(path))
			.header("User-Agent", PluginVersion.userAgent()).header("Content-Encoding", "gzip")
			.post(RequestBody.create(JSON, bytes.toByteArray())).build();
		try (Response response = http.newCall(request).execute()) {
			String body = response.body().string();
			assertEquals(body, 200, response.code());
			return gson.fromJson(body, JsonObject.class);
		}
	}

	private interface Condition {
		boolean met() throws Exception;
	}

	private static void await(Condition condition, String what) throws Exception {
		long deadline = System.currentTimeMillis() + 30_000;
		while (!condition.met()) {
			if (System.currentTimeMillis() > deadline) fail("Timed out waiting for: " + what);
			Thread.sleep(50);
		}
	}

	private static void inject(Object target, String name, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(target, value);
	}
}
