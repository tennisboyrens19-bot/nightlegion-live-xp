package com.revalclan.delivery;

import static org.junit.Assert.*;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.revalclan.util.WebhookService;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;
import net.runelite.client.util.Filepath;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * The outbox over the real WebhookService and OkHttp: a cold or failing
 * backend, then recovery, with gzip bodies the relay can decode and a
 * byte-identical replay the relay's content-hash key deduplicates.
 */
public class OutboxHttpIntegrationTest {
	@Rule public TemporaryFolder temporary = new TemporaryFolder();

	private final Gson gson = new Gson();
	private final AtomicLong now = new AtomicLong(1_800_000_000_000L);
	private MockWebServer server;
	private OkHttpClient http;
	private DeliveryOutbox outbox;
	private SyncHealth health;

	@Before
	public void setUp() throws Exception {
		server = new MockWebServer();
		InetAddress loopback = InetAddress.getByName("127.0.0.1");
		server.start(loopback, 0);
		http = new OkHttpClient.Builder().readTimeout(2, TimeUnit.SECONDS).retryOnConnectionFailure(false)
			.addInterceptor(chain -> chain.proceed(chain.request().newBuilder()
				.url(server.url("/reval-webhook").newBuilder().host(loopback.getHostAddress()).build()).build()))
			.build();
		health = new SyncHealth();
		WebhookService webhook = new WebhookService();
		inject(webhook, "httpClient", http);
		inject(webhook, "gson", gson);
		inject(webhook, "health", health);

		Path root = temporary.getRoot().toPath();
		Constructor<Filepath> constructor = Filepath.class.getDeclaredConstructor(Path.class, Path.class);
		constructor.setAccessible(true);

		outbox = new DeliveryOutbox(gson, health, ForkJoinPool.commonPool());
		outbox.setClock(now::get);
		outbox.useTransport(webhook);
		outbox.start(constructor.newInstance(root, root));
	}

	@After
	public void tearDown() throws Exception {
		outbox.stop();
		http.dispatcher().executorService().shutdownNow();
		server.shutdown();
	}

	@Test
	public void backendOutageThenRecoveryDeliversTheSameBytesOnce() throws Exception {
		server.enqueue(new MockResponse().setResponseCode(503).setBody("{\"status\":\"error\"}"));
		server.enqueue(new MockResponse().setResponseCode(200).setBody("{\"status\":\"success\"}"));

		Map<String, Object> data = new HashMap<>();
		data.put("eventType", "PET");
		data.put("petName", "Tumeken's guardian");
		String id = outbox.submit("PET", 77L, data, null);

		RecordedRequest first = server.takeRequest(5, TimeUnit.SECONDS);
		assertNotNull(first);
		awaitState(SyncHealth.State.RETRYING);
		assertEquals(1, health.snapshot().pending);

		now.addAndGet(DeliveryOutbox.MAX_BACKOFF_MS);
		outbox.onTick(77L, true);
		RecordedRequest second = server.takeRequest(5, TimeUnit.SECONDS);
		assertNotNull("retry must reach the server", second);
		awaitState(SyncHealth.State.CONNECTED);

		assertEquals("gzip", first.getHeader("Content-Encoding"));
		String firstBody = gunzip(first.getBody().readByteArray());
		String secondBody = gunzip(second.getBody().readByteArray());
		assertEquals(firstBody, secondBody);
		JsonObject parsed = gson.fromJson(firstBody, JsonObject.class);
		assertEquals(id, parsed.get("eventId").getAsString());
		assertEquals("Tumeken's guardian", parsed.get("petName").getAsString());
		assertEquals(0, health.snapshot().pending);
		assertEquals(2, server.getRequestCount());
	}

	private void awaitState(SyncHealth.State expected) throws InterruptedException {
		long deadline = System.currentTimeMillis() + 5000;
		while (health.snapshot().state != expected && System.currentTimeMillis() < deadline) Thread.sleep(10);
		assertEquals(expected, health.snapshot().state);
		// The outbox applies the result on its own thread just after the health update.
		Thread.sleep(50);
	}

	private static String gunzip(byte[] bytes) throws Exception {
		try (InputStreamReader reader = new InputStreamReader(new GZIPInputStream(new ByteArrayInputStream(bytes)), StandardCharsets.UTF_8)) {
			StringBuilder out = new StringBuilder();
			char[] buffer = new char[1024];
			int read;
			while ((read = reader.read(buffer)) > 0) out.append(buffer, 0, read);
			return out.toString();
		}
	}

	private static void inject(Object target, String name, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(target, value);
	}
}
