package com.revalclan.api;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.revalclan.nightlegion.NightLegionAuthentication;
import com.revalclan.util.PluginVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * NightLegion 2.0 member endpoints for the Activity tab: own recent activity,
 * weekly standings, linked characters and website sharing. Uses the same
 * authenticated client (link token + current character headers) as every
 * other plugin call; callbacks arrive on the OkHttp thread.
 */
@Singleton
public class CompanionApi {
	private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
	static final String BASE = NightLegionAuthentication.ORIGIN + "/plugin";

	private final Gson gson;
	private OkHttpClient http;

	@Inject
	public CompanionApi(Gson gson) {
		this.gson = gson;
	}

	@Inject
	void connect(OkHttpClient client, NightLegionAuthentication authentication) {
		this.http = authentication.decorate(client);
	}

	/** Test seam. */
	void useClient(OkHttpClient client) {
		this.http = client;
	}

	public void activity(Consumer<JsonObject> ok, Consumer<String> failed) {
		call("GET", "/activity?limit=15", null, ok, failed);
	}

	public void weekly(Consumer<JsonObject> ok, Consumer<String> failed) {
		call("GET", "/weekly", null, ok, failed);
	}

	public void characters(Consumer<JsonObject> ok, Consumer<String> failed) {
		call("GET", "/characters", null, ok, failed);
	}

	public void unlinkCharacter(String characterId, Consumer<JsonObject> ok, Consumer<String> failed) {
		call("POST", "/characters/unlink", gson.toJson(Collections.singletonMap("characterId", characterId)), ok, failed);
	}

	public void setShareActivity(boolean share, Consumer<JsonObject> ok, Consumer<String> failed) {
		call("POST", "/privacy", gson.toJson(Collections.singletonMap("shareActivity", share)), ok, failed);
	}

	private void call(String method, String path, String body, Consumer<JsonObject> ok, Consumer<String> failed) {
		if (http == null) {
			failed.accept("NightLegion is starting");
			return;
		}
		Request.Builder request = new Request.Builder()
			.url(BASE + path)
			.addHeader("Accept", "application/json")
			.addHeader("User-Agent", PluginVersion.userAgent());
		if ("POST".equals(method)) {
			request.post(RequestBody.create(JSON, (body == null ? "{}" : body).getBytes(StandardCharsets.UTF_8)));
		} else {
			request.get();
		}
		http.newCall(request.build()).enqueue(new Callback() {
			@Override
			public void onFailure(Call call, IOException e) {
				failed.accept(e.getMessage() != null ? e.getMessage() : "Network error");
			}

			@Override
			public void onResponse(Call call, Response response) {
				try (response) {
					ResponseBody responseBody = response.body();
					String text = responseBody == null ? "" : responseBody.string();
					JsonObject json = null;
					try {
						json = gson.fromJson(text, JsonObject.class);
					} catch (Exception ignored) {
						// Non-JSON error page (cold start proxy etc.).
					}
					if (response.isSuccessful() && json != null && json.has("data") && json.get("data").isJsonObject()) {
						ok.accept(json.getAsJsonObject("data"));
						return;
					}
					String message = json != null && json.has("message") && json.get("message").isJsonPrimitive()
						? json.get("message").getAsString() : "HTTP " + response.code();
					failed.accept(message);
				} catch (IOException e) {
					failed.accept(e.getMessage() != null ? e.getMessage() : "Network error");
				}
			}
		});
	}
}
