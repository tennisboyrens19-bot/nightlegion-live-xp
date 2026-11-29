package com.revalclan.util;

import com.revalclan.delivery.DeliveryOutbox;
import com.revalclan.delivery.SyncHealth;
import com.revalclan.nightlegion.NightLegionAuthentication;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.GZIPOutputStream;

@Slf4j
@Singleton
public class WebhookService implements DeliveryOutbox.Transport {
	private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
	private static final MediaType GZIP = MediaType.parse("application/gzip");
	private static final MediaType JPEG = MediaType.parse("image/jpeg");
	private static final String WEBHOOK_URL = "https://nightlegion-livexp.onrender.com/reval-webhook";

	private OkHttpClient httpClient;
	@Inject void connectNightLegion(OkHttpClient client, NightLegionAuthentication authentication) {
		this.httpClient = authentication.decorate(client);
	}

	@Inject
	private Gson gson;

	@Inject
	private SyncHealth health;

	/**
	 * Outbox transport: posts an already-serialised payload exactly as stored,
	 * so a retry is byte-identical to the first attempt. Reports the raw status
	 * (or transport error) and any Retry-After value back to the outbox.
	 */
	@Override
	public void send(String payloadJson, byte[] screenshotJpeg, DeliveryOutbox.Callback done) {
		final Request request;
		try {
			request = buildRequest(gzip(payloadJson.getBytes(StandardCharsets.UTF_8)), screenshotJpeg);
		} catch (IOException e) {
			done.done(0, e, null);
			return;
		}
		httpClient.newCall(request).enqueue(new Callback() {
			@Override
			public void onFailure(Call call, IOException e) {
				log.debug("NightLegion delivery failed: {}", e.getMessage());
				done.done(0, e, null);
			}

			@Override
			public void onResponse(Call call, Response response) {
				try (response) {
					done.done(response.code(), null, response.header("Retry-After"));
				}
			}
		});
	}

	/** Outbox backlog transport: several stored payloads in one gzip request. */
	@Override
	public void sendBatch(String batchJson, DeliveryOutbox.BatchCallback done) {
		final Request request;
		try {
			request = new Request.Builder()
				.url(WEBHOOK_URL + "/batch")
				.addHeader("User-Agent", PluginVersion.userAgent())
				.addHeader("Content-Type", "application/json")
				.addHeader("Content-Encoding", "gzip")
				.post(RequestBody.create(JSON, gzip(batchJson.getBytes(StandardCharsets.UTF_8))))
				.build();
		} catch (IOException e) {
			done.done(0, e, null, null);
			return;
		}
		httpClient.newCall(request).enqueue(new Callback() {
			@Override
			public void onFailure(Call call, IOException e) {
				log.debug("NightLegion batch delivery failed: {}", e.getMessage());
				done.done(0, e, null, null);
			}

			@Override
			public void onResponse(Call call, Response response) {
				try (response) {
					ResponseBody body = response.body();
					String text = null;
					try {
						text = body == null ? null : body.string();
					} catch (IOException e) {
						done.done(0, e, null, null);
						return;
					}
					done.done(response.code(), null, response.header("Retry-After"), text);
				}
			}
		});
	}

	private Request buildRequest(byte[] payload, byte[] screenshotJpeg) {
		Request.Builder request = new Request.Builder()
			.url(WEBHOOK_URL)
			.addHeader("User-Agent", PluginVersion.userAgent());

		if (screenshotJpeg == null) {
			request.post(RequestBody.create(JSON, payload))
				.addHeader("Content-Type", "application/json")
				.addHeader("Content-Encoding", "gzip");
		} else {
			request.post(new MultipartBody.Builder()
				.setType(MultipartBody.FORM)
				.addFormDataPart("payload", "payload.json.gz", RequestBody.create(GZIP, payload))
				.addFormDataPart("screenshot", "screenshot.jpg", RequestBody.create(JPEG, screenshotJpeg))
				.build());
		}
		return request.build();
	}

	private void recordHealth(int status, Exception error) {
		if (health == null) return;
		long now = System.currentTimeMillis();
		if (error == null && status >= 200 && status < 300) health.recordSuccess(now);
		else health.recordFailure(now, status, error);
	}

	/**
	 * Async send; hands the parsed JSON response to the consumer on success
	 * (null consumer = fire and forget).
	 * Consumer runs on the HTTP thread — do not touch the client from it.
	 */
	public void sendDataAsync(Map<String, Object> data, Consumer<JsonObject> onResponse) {
		sendDataAsync(data, null, onResponse);
	}

	/**
	 * Async send with an optional JPEG screenshot. Without one the body is the
	 * gzipped JSON. With one the request is multipart: the gzipped JSON in a
	 * {@code payload} part and the image as raw bytes in a {@code screenshot}
	 * part, which saves the third that base64 inside the JSON would add.
	 *
	 * @param data The event data
	 * @param screenshotJpeg JPEG bytes, or null
	 * @param onResponse Optional consumer for the parsed JSON response body
	 */
	public void sendDataAsync(Map<String, Object> data, byte[] screenshotJpeg, Consumer<JsonObject> onResponse) {
		sendDataAsync(data, screenshotJpeg, onResponse, null);
	}

	public void sendDataAsync(Map<String, Object> data, byte[] screenshotJpeg,
		Consumer<JsonObject> onResponse, Consumer<Exception> onFailure) {
		try {
			byte[] payload = gzip(gson.toJson(data).getBytes(StandardCharsets.UTF_8));

			httpClient.newCall(buildRequest(payload, screenshotJpeg)).enqueue(new Callback() {
				@Override
				public void onFailure(Call call, IOException e) {
					log.error("Failed to send data to webhook: {}", e.getMessage());
					recordHealth(0, e);
					reportFailure(onFailure, e);
				}

				@Override
				public void onResponse(Call call, Response response) {
					try {
						recordHealth(response.code(), null);
						if (!response.isSuccessful()) {
							log.warn("Webhook returned non-successful status: {}", response.code());
							reportFailure(onFailure, new IOException("Webhook HTTP " + response.code()));
							return;
						}
						if (onResponse == null) return;
						if (response.body() == null) {
							reportFailure(onFailure, new IOException("Empty webhook acknowledgement"));
							return;
						}
						JsonObject parsed = parseJsonOrNull(response);
						if (parsed == null) {
							reportFailure(onFailure, new IOException("Invalid webhook acknowledgement"));
							return;
						}
						try {
							onResponse.accept(parsed);
						} catch (Exception e) {
							log.warn("Webhook response handler failed: {}", e.getMessage());
						}
					} finally {
						response.close();
					}
				}
			});
		} catch (IOException e) {
			log.error("Failed to prepare webhook data: {}", e.getMessage());
			reportFailure(onFailure, e);
		} catch (Exception e) {
			log.error("Unexpected error preparing webhook", e);
			reportFailure(onFailure, e);
		}
	}

	private static void reportFailure(Consumer<Exception> onFailure, Exception error) {
		if (onFailure == null) return;
		try {
			onFailure.accept(error);
		} catch (Exception e) {
			log.warn("Webhook failure handler failed: {}", e.getMessage());
		}
	}

	private static byte[] gzip(byte[] bytes) throws IOException {
		ByteArrayOutputStream byteStream = new ByteArrayOutputStream();
		try (GZIPOutputStream gzipStream = new GZIPOutputStream(byteStream)) {
			gzipStream.write(bytes);
		}
		return byteStream.toByteArray();
	}

	private JsonObject parseJsonOrNull(Response response) {
		try {
			return gson.fromJson(response.body().string(), JsonObject.class);
		} catch (Exception e) {
			log.warn("Failed to parse webhook response: {}", e.getMessage());
			return null;
		}
	}
}
