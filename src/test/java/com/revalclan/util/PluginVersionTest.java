package com.revalclan.util;

import static org.junit.Assert.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;
import org.junit.Test;

public class PluginVersionTest {
	@Test public void hubManifestVersionIsReadFirst() {
		String hub = "{\"plugins\":[\"com.revalclan.RevalClanPlugin\"],\"internalName\":\"nightlegion\","
			+ "\"displayName\":\"NightLegion\",\"version\":\"2.20.1-nightlegion.5\",\"createdAt\":1}";
		assertEquals("2.20.1-nightlegion.5", PluginVersion.fromHubManifest(hub));
		assertNull(PluginVersion.fromHubManifest("{\"displayName\":\"NightLegion\"}"));
		assertNull(PluginVersion.fromHubManifest(null));
	}

	@Test public void propertiesFallbackForLocalBuilds() {
		assertEquals("2.20.1-nightlegion.5", PluginVersion.fromProperties("displayName=NightLegion\nversion=2.20.1-nightlegion.5\n"));
		assertNull(PluginVersion.fromProperties("version=\n"));
		assertNull(PluginVersion.fromProperties(null));
	}

	@Test public void userAgentCarriesTheListedVersion() throws IOException {
		Properties listed = new Properties();
		try (InputStream in = Files.newInputStream(Paths.get("runelite-plugin.properties"))) {
			listed.load(in);
		}
		assertEquals(listed.getProperty("version"), PluginVersion.version());
		assertEquals("RuneLite-NightLegion-Plugin/" + listed.getProperty("version"), PluginVersion.userAgent());
	}

	@Test public void shippedLicenceTextsMatchTheRepositoryCopies() throws IOException {
		String[][] pairs = {
			{"LICENSE", "LICENSE"},
			{"THIRD_PARTY_NOTICES.md", "THIRD_PARTY_NOTICES.md"},
			{"LICENSES/reval-LICENSE.txt", "reval-LICENSE.txt"},
			{"LICENSES/dink-LICENSE.txt", "dink-LICENSE.txt"},
			{"LICENSES/templeOSRS-LICENSE.txt", "templeOSRS-LICENSE.txt"},
		};
		for (String[] pair : pairs) {
			try (InputStream shipped = PluginVersion.class.getResourceAsStream("/com/revalclan/legal/" + pair[1])) {
				assertNotNull("missing shipped " + pair[1], shipped);
				assertEquals(pair[0] + " and its shipped copy differ",
					normalized(Files.readAllBytes(Paths.get(pair[0]))), normalized(readAll(shipped)));
			}
		}
	}

	private static String normalized(byte[] bytes) {
		return new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n");
	}

	private static byte[] readAll(InputStream in) throws IOException {
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		byte[] buffer = new byte[4096];
		int n;
		while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
		return out.toByteArray();
	}
}
