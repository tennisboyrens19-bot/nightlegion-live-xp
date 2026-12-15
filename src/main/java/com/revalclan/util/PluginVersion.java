package com.revalclan.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;

/**
 * The plugin's own version. Every HTTP call to the NightLegion backend identifies
 * itself with {@link #userAgent()} so the server can tell which builds are running.
 *
 * <p>Plugin Hub builds do not run this repository's Gradle resource tasks; they add
 * their own {@code runelite_plugin.json} (with the listed version) to the jar
 * instead, so that is read first. Local and test builds fall back to the
 * {@code runelite-plugin.properties} copy that build.gradle places in the jar.
 */
@Slf4j
public final class PluginVersion {
	private static final String USER_AGENT_PREFIX = "RuneLite-NightLegion-Plugin/";
	private static final String HUB_MANIFEST = "/runelite_plugin.json";
	private static final String RESOURCE = "/com/revalclan/runelite-plugin.properties";
	private static final Pattern HUB_VERSION = Pattern.compile("\"version\"\\s*:\\s*\"([0-9A-Za-z.+_-]{1,40})\"");
	private static final int MAX_MANIFEST_BYTES = 64 * 1024;
	private static final String VERSION = load();

	private PluginVersion() {
	}

	public static String userAgent() {
		return USER_AGENT_PREFIX + VERSION;
	}

	public static String version() {
		return VERSION;
	}

	private static String load() {
		String hub = fromHubManifest(read(HUB_MANIFEST));
		if (hub != null) {
			return hub;
		}
		String local = fromProperties(read(RESOURCE));
		return local != null ? local : "unknown";
	}

	static String fromHubManifest(String json) {
		if (json == null) {
			return null;
		}
		Matcher matcher = HUB_VERSION.matcher(json);
		return matcher.find() ? matcher.group(1) : null;
	}

	static String fromProperties(String text) {
		if (text == null) {
			return null;
		}
		try {
			Properties props = new Properties();
			props.load(new java.io.StringReader(text));
			String version = props.getProperty("version", "").trim();
			return version.isEmpty() ? null : version;
		} catch (IOException e) {
			return null;
		}
	}

	private static String read(String resource) {
		try (InputStream in = PluginVersion.class.getResourceAsStream(resource)) {
			if (in == null) {
				return null;
			}
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buffer = new byte[4096];
			int n;
			while ((n = in.read(buffer)) != -1 && out.size() <= MAX_MANIFEST_BYTES) {
				out.write(buffer, 0, n);
			}
			return out.toString(StandardCharsets.UTF_8.name());
		} catch (IOException e) {
			log.debug("Could not read {}", resource, e);
			return null;
		}
	}
}
