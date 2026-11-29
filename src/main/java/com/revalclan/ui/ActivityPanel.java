package com.revalclan.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.revalclan.api.CompanionApi;
import com.revalclan.ui.components.LoginPrompt;
import com.revalclan.ui.components.RefreshButton;
import com.revalclan.ui.constants.UIConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.Locale;
import java.util.function.LongSupplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.FontManager;

/**
 * "Activity" tab: this week's standing and clan top 10, the member's own recent
 * activity with its verification label and points, linked characters and the
 * website sharing switch. Every request runs off the EDT; rendering on it.
 */
public class ActivityPanel extends JPanel {
	private final JPanel content = new JPanel();
	private CompanionApi api;
	private LongSupplier clock = System::currentTimeMillis;
	private RefreshButton refresh;
	private long generation;
	private boolean loggedIn;

	// Last successful sections, kept so one failing call does not blank the others.
	JsonObject weekly;
	JsonObject activity;
	JsonObject characters;
	String error;

	public ActivityPanel() {
		setLayout(new BorderLayout());
		setBackground(UIConstants.BACKGROUND);
		content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
		content.setBackground(UIConstants.BACKGROUND);
		content.setBorder(new EmptyBorder(8, 8, 8, 8));

		JPanel wrapper = new JPanel(new BorderLayout()) {
			@Override
			public Dimension getPreferredSize() {
				Dimension size = super.getPreferredSize();
				if (getParent() != null) size.width = getParent().getWidth();
				return size;
			}
		};
		wrapper.setBackground(UIConstants.BACKGROUND);
		wrapper.add(content, BorderLayout.NORTH);
		JScrollPane scroll = new JScrollPane(wrapper);
		scroll.setBorder(null);
		scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		scroll.getViewport().setBackground(UIConstants.BACKGROUND);
		add(scroll, BorderLayout.CENTER);
		showLoggedOut();
	}

	public void init(CompanionApi api) {
		this.api = api;
	}

	/** Test seam. */
	void setClock(LongSupplier clock) {
		this.clock = clock;
	}

	public void onLoggedIn() {
		loggedIn = true;
	}

	public void onLoggedOut() {
		loggedIn = false;
		generation++;
		weekly = activity = characters = null;
		showLoggedOut();
	}

	/** EDT. Fetches all three sections in parallel. */
	public void refresh() {
		if (!loggedIn || api == null) {
			showLoggedOut();
			return;
		}
		long request = ++generation;
		error = null;
		if (refresh != null) refresh.setLoading(true);
		else render();
		api.weekly(data -> deliver(request, () -> weekly = data), message -> deliver(request, () -> error = message));
		api.activity(data -> deliver(request, () -> activity = data), message -> deliver(request, () -> error = message));
		api.characters(data -> deliver(request, () -> characters = data), message -> deliver(request, () -> error = message));
	}

	private void deliver(long request, Runnable update) {
		SwingUtilities.invokeLater(() -> {
			if (request != generation) return;
			update.run();
			render();
		});
	}

	private void showLoggedOut() {
		content.removeAll();
		content.add(new LoginPrompt("Activity"));
		content.revalidate();
		content.repaint();
	}

	void render() {
		content.removeAll();
		JPanel header = new JPanel(new BorderLayout());
		header.setOpaque(false);
		header.setAlignmentX(Component.LEFT_ALIGNMENT);
		header.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
		header.add(title("ACTIVITY"), BorderLayout.WEST);
		refresh = new RefreshButton(this::refresh);
		header.add(refresh, BorderLayout.EAST);
		content.add(header);

		if (error != null && weekly == null && activity == null && characters == null) {
			content.add(note("Could not reach NightLegion: " + error, UIConstants.ERROR_COLOR));
		}
		renderWeek();
		renderLeaderboard();
		renderActivity();
		renderCharacters();
		content.revalidate();
		content.repaint();
	}

	private void renderWeek() {
		if (weekly == null || !weekly.has("me")) return;
		JsonObject me = weekly.getAsJsonObject("me");
		JPanel card = card("THIS WEEK");
		JPanel grid = new JPanel(new GridLayout(2, 2, 6, 4));
		grid.setOpaque(false);
		grid.add(stat("Points", points(num(me, "points")), UIConstants.POINTS_COLOR));
		grid.add(stat("Clan position", me.has("position") && !me.get("position").isJsonNull()
			? "#" + me.get("position").getAsInt() : "—", UIConstants.ACCENT_GOLD));
		grid.add(stat("Last week", points(num(me, "lastWeekPoints")), UIConstants.TEXT_PRIMARY));
		grid.add(stat("Total", points(num(me, "totalPoints")), UIConstants.TEXT_PRIMARY));
		card.add(grid);
		String next = str(me, "nextRank");
		card.add(note(next.isEmpty() ? str(me, "rank") + " — top rank reached"
			: str(me, "rank") + " · " + points(num(me, "pointsToNextRank")) + " to " + next, UIConstants.TEXT_SECONDARY));
		content.add(card);
	}

	private void renderLeaderboard() {
		if (weekly == null || !weekly.has("leaderboard")) return;
		JsonArray rows = weekly.getAsJsonArray("leaderboard");
		JPanel card = card("WEEKLY TOP 10");
		if (rows.size() == 0) card.add(note("No points earned yet this week.", UIConstants.TEXT_MUTED));
		for (JsonElement element : rows) {
			JsonObject row = element.getAsJsonObject();
			card.add(line("#" + row.get("rank").getAsInt() + "  " + str(row, "rsn"), points(num(row, "points")),
				UIConstants.TEXT_PRIMARY, UIConstants.POINTS_COLOR));
		}
		content.add(card);
	}

	private void renderActivity() {
		if (activity == null || !activity.has("items")) return;
		JsonArray items = activity.getAsJsonArray("items");
		JPanel card = card("RECENT ACTIVITY");
		if (items.size() == 0) card.add(note("Nothing tracked yet. Drops, pets, levels and more appear here.", UIConstants.TEXT_MUTED));
		for (JsonElement element : items) {
			JsonObject item = element.getAsJsonObject();
			String label = str(item, "verification");
			double earned = num(item, "points");
			String right = earned != 0 ? (earned > 0 ? "+" : "") + points(earned) : "";
			card.add(line(capitalise(str(item, "title")), right, UIConstants.TEXT_PRIMARY, UIConstants.POINTS_COLOR));
			JLabel meta = small(str(item, "rsn") + " · " + ago(item.get("occurredAt").getAsLong()) + " · " + labelText(label),
				labelColour(label));
			meta.setToolTipText(labelTooltip(label));
			card.add(meta);
			card.add(Box.createVerticalStrut(4));
		}
		content.add(card);
	}

	private void renderCharacters() {
		if (characters == null || !characters.has("characters")) return;
		JPanel card = card("LINKED CHARACTERS");
		for (JsonElement element : characters.getAsJsonArray("characters")) {
			JsonObject row = element.getAsJsonObject();
			boolean current = row.has("current") && row.get("current").getAsBoolean();
			JPanel line = new JPanel(new BorderLayout());
			line.setOpaque(false);
			line.setAlignmentX(Component.LEFT_ALIGNMENT);
			line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
			JLabel name = small(str(row, "rsn") + (current ? "  (logged in)" : ""), current ? UIConstants.ACCENT_GREEN : UIConstants.TEXT_PRIMARY);
			name.setToolTipText("Last seen " + ago(row.get("lastSeenAt").getAsLong() * 1000) + " · plugin " + str(row, "pluginVersion"));
			line.add(name, BorderLayout.CENTER);
			if (!current) {
				JButton unlink = new JButton("Unlink");
				unlink.setFont(FontManager.getRunescapeSmallFont());
				unlink.setFocusPainted(false);
				unlink.setToolTipText("Stop treating this character as yours. It can be linked again by logging in with it.");
				unlink.addActionListener(e -> confirmUnlink(str(row, "id"), str(row, "rsn")));
				line.add(unlink, BorderLayout.EAST);
			}
			card.add(line);
		}
		boolean share = !characters.has("shareActivity") || characters.get("shareActivity").getAsBoolean();
		JCheckBox sharing = new JCheckBox("Show my activity on the website", share);
		sharing.setOpaque(false);
		sharing.setForeground(UIConstants.TEXT_SECONDARY);
		sharing.setFont(FontManager.getRunescapeSmallFont());
		sharing.setAlignmentX(Component.LEFT_ALIGNMENT);
		sharing.setToolTipText("Your drops, pets and milestones appear in the clan activity feed. Points are unaffected.");
		sharing.addActionListener(e -> api.setShareActivity(sharing.isSelected(),
			data -> SwingUtilities.invokeLater(() -> characters.addProperty("shareActivity", sharing.isSelected())),
			message -> SwingUtilities.invokeLater(() -> {
				sharing.setSelected(!sharing.isSelected());
				JOptionPane.showMessageDialog(this, "Could not update sharing: " + message);
			})));
		card.add(sharing);
		content.add(card);
	}

	private void confirmUnlink(String id, String rsn) {
		int answer = JOptionPane.showConfirmDialog(this,
			"Unlink " + rsn + " from your NightLegion account?\nIts history and points stay; you can link it again by logging in with it.",
			"Unlink character", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
		if (answer != JOptionPane.OK_OPTION) return;
		api.unlinkCharacter(id, data -> SwingUtilities.invokeLater(this::refresh),
			message -> SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, "Could not unlink: " + message)));
	}

	// ── formatting ───────────────────────────────────────────────────────

	static String labelText(String label) {
		switch (label) {
			case "staff_confirmed": return "staff-confirmed";
			case "corroborated": return "WOM-corroborated";
			case "pending_review": return "held for review";
			case "voided": return "removed by staff";
			default: return "client-reported";
		}
	}

	static String labelTooltip(String label) {
		switch (label) {
			case "staff_confirmed": return "Reviewed and confirmed by clan staff.";
			case "corroborated": return "Wise Old Man's hiscores have reached this level or kill count. That supports the claim but does not prove this specific event.";
			case "pending_review": return "High-value or unusual event: points and bingo progress are added once staff approve it.";
			case "voided": return "Staff removed this event; its points were reversed.";
			default: return "Reported by your RuneLite client and accepted by NightLegion.";
		}
	}

	private static Color labelColour(String label) {
		switch (label) {
			case "staff_confirmed": return UIConstants.ACCENT_GREEN;
			case "corroborated": return UIConstants.ACCENT_BLUE;
			case "pending_review": return UIConstants.ACCENT_ORANGE;
			case "voided": return UIConstants.ERROR_COLOR;
			default: return UIConstants.TEXT_MUTED;
		}
	}

	String ago(long epochMillisOrSeconds) {
		long millis = epochMillisOrSeconds < 10_000_000_000L ? epochMillisOrSeconds * 1000 : epochMillisOrSeconds;
		long minutes = Math.max(0, (clock.getAsLong() - millis) / 60_000);
		if (minutes < 1) return "just now";
		if (minutes < 60) return minutes + "m ago";
		if (minutes < 48 * 60) return (minutes / 60) + "h ago";
		return (minutes / 1440) + "d ago";
	}

	static String points(double value) {
		return value == Math.rint(value) ? String.format(Locale.ROOT, "%,d", (long) value)
			: String.format(Locale.ROOT, "%,.1f", value);
	}

	private static String capitalise(String text) {
		return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
	}

	private static double num(JsonObject object, String key) {
		return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsDouble() : 0;
	}

	private static String str(JsonObject object, String key) {
		return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
	}

	private static JLabel title(String text) {
		JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeBoldFont());
		label.setForeground(UIConstants.ACCENT_GOLD);
		return label;
	}

	private static JLabel small(String text, Color colour) {
		JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(colour);
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		return label;
	}

	private static JLabel note(String text, Color colour) {
		JLabel label = small("<html>" + escape(text) + "</html>", colour);
		label.setBorder(new EmptyBorder(4, 0, 2, 0));
		return label;
	}

	private static String escape(String text) {
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static JPanel card(String heading) {
		JPanel card = new JPanel();
		card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
		card.setBackground(UIConstants.CARD_BG);
		card.setAlignmentX(Component.LEFT_ALIGNMENT);
		card.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, 0, 0, 0, UIConstants.BORDER_COLOR), new EmptyBorder(8, 8, 8, 8)));
		JLabel label = small(heading, UIConstants.ACCENT_GOLD);
		label.setFont(FontManager.getRunescapeBoldFont());
		card.add(label);
		card.add(Box.createVerticalStrut(4));
		return withGap(card);
	}

	private static JPanel withGap(JPanel card) {
		card.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
		JPanel outer = new JPanel();
		outer.setLayout(new BoxLayout(outer, BoxLayout.Y_AXIS));
		outer.setOpaque(false);
		outer.setAlignmentX(Component.LEFT_ALIGNMENT);
		outer.setBorder(new EmptyBorder(6, 0, 0, 0));
		outer.add(card);
		return new DelegatingCard(outer, card);
	}

	private static JPanel stat(String label, String value, Color colour) {
		JPanel panel = new JPanel(new BorderLayout());
		panel.setOpaque(false);
		panel.add(small(label, UIConstants.TEXT_MUTED), BorderLayout.NORTH);
		JLabel big = small(value, colour);
		big.setFont(FontManager.getRunescapeBoldFont());
		panel.add(big, BorderLayout.CENTER);
		return panel;
	}

	private static JPanel line(String left, String right, Color leftColour, Color rightColour) {
		JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setOpaque(false);
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 18));
		JLabel l = small(left, leftColour);
		l.setToolTipText(left);
		row.add(l, BorderLayout.CENTER);
		if (!right.isEmpty()) row.add(small(right, rightColour), BorderLayout.EAST);
		return row;
	}

	/** Outer spacing panel that forwards add() to the inner card. */
	private static final class DelegatingCard extends JPanel {
		private final JPanel inner;

		DelegatingCard(JPanel outer, JPanel inner) {
			super(new BorderLayout());
			this.inner = inner;
			setOpaque(false);
			setAlignmentX(Component.LEFT_ALIGNMENT);
			super.addImpl(outer, BorderLayout.CENTER, -1);
		}

		@Override
		protected void addImpl(Component comp, Object constraints, int index) {
			inner.add(comp);
		}
	}
}
