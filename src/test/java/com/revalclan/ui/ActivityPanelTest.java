package com.revalclan.ui;

import static org.junit.Assert.*;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import org.junit.Test;

/** Rendering of the Activity tab from relay payloads (headless). */
public class ActivityPanelTest {
	private static final long NOW = 1_800_000_000_000L;
	private final Gson gson = new Gson();

	private static List<String> texts(Container root) {
		List<String> out = new ArrayList<>();
		for (Component child : root.getComponents()) {
			if (child instanceof JLabel) out.add(((JLabel) child).getText());
			if (child instanceof AbstractButton) out.add(((AbstractButton) child).getText());
			if (child instanceof Container) out.addAll(texts((Container) child));
		}
		return out;
	}

	private ActivityPanel panel() {
		ActivityPanel panel = new ActivityPanel();
		panel.setClock(() -> NOW);
		panel.weekly = gson.fromJson("{\"me\":{\"points\":42.5,\"position\":3,\"lastWeekPoints\":10,"
			+ "\"totalPoints\":1200,\"rank\":\"Sapphire\",\"nextRank\":\"Emerald\",\"pointsToNextRank\":300},"
			+ "\"leaderboard\":[{\"rank\":1,\"rsn\":\"Top Player\",\"points\":90}]}", JsonObject.class);
		panel.activity = gson.fromJson("{\"items\":[{\"rsn\":\"Main\",\"type\":\"PET\",\"title\":\"got a new pet: Olmlet\","
			+ "\"occurredAt\":" + (NOW / 1000 - 7200) + ",\"verification\":\"corroborated\",\"points\":15}]}", JsonObject.class);
		panel.characters = gson.fromJson("{\"shareActivity\":true,\"characters\":["
			+ "{\"id\":\"aaaaaaaaaaaaaaaaaaaa\",\"rsn\":\"Main\",\"current\":true,\"lastSeenAt\":1,\"pluginVersion\":\"x\"},"
			+ "{\"id\":\"bbbbbbbbbbbbbbbbbbbb\",\"rsn\":\"Old Alt\",\"current\":false,\"lastSeenAt\":1,\"pluginVersion\":\"x\"}]}",
			JsonObject.class);
		return panel;
	}

	@Test
	public void rendersWeekLeaderboardActivityAndCharacters() {
		ActivityPanel panel = panel();
		panel.render();
		List<String> text = texts(panel);
		assertTrue(text.contains("42.5"));
		assertTrue(text.contains("#3"));
		assertTrue(text.contains("<html>Sapphire · 300 to Emerald</html>"));
		assertTrue(text.contains("#1  Top Player"));
		assertTrue(text.contains("Got a new pet: Olmlet"));
		assertTrue(text.contains("+15"));
		assertTrue(text.contains("Main · 2h ago · WOM-corroborated"));
		assertTrue(text.contains("Main  (logged in)"));
		assertTrue(text.contains("Old Alt"));
		assertEquals("Only the non-current character can be unlinked", 1,
			text.stream().filter("Unlink"::equals).count());
		assertTrue(text.contains("Show my activity on the website"));
	}

	@Test
	public void sectionsThatFailedAreOmittedNotBlank() {
		ActivityPanel panel = panel();
		panel.activity = null;
		panel.render();
		List<String> text = texts(panel);
		assertTrue(text.contains("WEEKLY TOP 10"));
		assertFalse(text.contains("RECENT ACTIVITY"));
	}

	@Test
	public void labelsAndFormatting() {
		assertEquals("client-reported", ActivityPanel.labelText("client_reported"));
		assertEquals("WOM-corroborated", ActivityPanel.labelText("corroborated"));
		assertEquals("staff-confirmed", ActivityPanel.labelText("staff_confirmed"));
		assertEquals("held for review", ActivityPanel.labelText("pending_review"));
		assertEquals("Unknown labels never claim verification", "client-reported", ActivityPanel.labelText("verified"));
		assertEquals("removed by staff", ActivityPanel.labelText("voided"));
		assertEquals("1,200", ActivityPanel.points(1200));
		assertEquals("2.5", ActivityPanel.points(2.5));
		ActivityPanel panel = new ActivityPanel();
		panel.setClock(() -> NOW);
		assertEquals("just now", panel.ago(NOW));
		assertEquals("5m ago", panel.ago(NOW - 5 * 60_000));
		assertEquals("3d ago", panel.ago(NOW / 1000 - 3 * 86400));
	}
}
