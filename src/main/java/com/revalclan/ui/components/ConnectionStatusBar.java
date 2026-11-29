package com.revalclan.ui.components;

import com.revalclan.delivery.SyncHealth;
import com.revalclan.ui.constants.UIConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.FontManager;
import net.runelite.client.util.LinkBrowser;

/**
 * Compact website-connection strip under the panel header: status dot, what
 * is happening, when the last successful sync was and how many events are
 * waiting, plus one row of links into the matching website pages.
 */
public class ConnectionStatusBar extends JPanel {
	private final String websiteUrl;
	private final SyncHealth health;
	private final StatusDot dot = new StatusDot();
	private final JLabel status = new JLabel();
	private final JLabel detail = new JLabel();
	private final Runnable listener = () -> SwingUtilities.invokeLater(this::refresh);
	private final Timer ticker = new Timer(30_000, e -> refresh());
	private volatile String profileName;

	public ConnectionStatusBar(SyncHealth health, String websiteUrl) {
		super(new BorderLayout(0, 3));
		this.health = health;
		this.websiteUrl = websiteUrl.endsWith("/") ? websiteUrl : websiteUrl + "/";
		setBackground(UIConstants.BACKGROUND);
		setBorder(new EmptyBorder(0, 8, 6, 8));

		JPanel card = new JPanel(new BorderLayout(6, 0));
		card.setBackground(UIConstants.CARD_BG);
		card.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(1, 1, 1, 1, UIConstants.BORDER_COLOR), new EmptyBorder(4, 6, 4, 6)));

		status.setFont(FontManager.getRunescapeSmallFont());
		detail.setFont(FontManager.getRunescapeSmallFont());
		detail.setForeground(UIConstants.TEXT_MUTED);
		detail.setHorizontalAlignment(JLabel.RIGHT);

		JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
		left.setOpaque(false);
		left.add(dot);
		left.add(status);
		card.add(left, BorderLayout.WEST);
		card.add(detail, BorderLayout.EAST);

		JPanel links = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
		links.setOpaque(false);
		links.add(link("Profile", "Your NightLegion profile on the website", this::profileUrl));
		links.add(link("Events", "Clan events and bingo", () -> this.websiteUrl + "events"));
		links.add(link("Ranks", "Rank requirements and point sources", () -> this.websiteUrl + "ranks"));
		links.add(link("Hiscores", "Clan leaderboard", () -> this.websiteUrl + "leaderboard"));

		add(card, BorderLayout.NORTH);
		add(links, BorderLayout.SOUTH);

		health.addListener(listener);
		ticker.setRepeats(true);
		ticker.start();
		refresh();
	}

	/** Called with the logged-in character's display name (or null on logout). */
	public void setProfileName(String name) {
		profileName = name;
	}

	public void dispose() {
		ticker.stop();
		health.removeListener(listener);
	}

	void refresh() {
		SyncHealth.Snapshot snapshot = health.snapshot();
		long now = System.currentTimeMillis();
		status.setText(headline(snapshot.state));
		status.setForeground(snapshot.state == SyncHealth.State.CONNECTED ? UIConstants.TEXT_PRIMARY : UIConstants.TEXT_SECONDARY);
		dot.color = color(snapshot.state);
		detail.setText(detail(snapshot, now));
		String tooltip = "<html>" + escape(snapshot.message)
			+ (snapshot.lastSuccessAt > 0 ? "<br>Last successful sync: " + relativeAge(now, snapshot.lastSuccessAt) : "")
			+ (snapshot.pending > 0 ? "<br>" + snapshot.pending + " event(s) saved and waiting to send" : "")
			+ (snapshot.rejected > 0 ? "<br>" + snapshot.rejected + " event(s) rejected this session" : "")
			+ "</html>";
		setToolTipText(tooltip);
		status.setToolTipText(tooltip);
		detail.setToolTipText(tooltip);
		dot.repaint();
	}

	static String headline(SyncHealth.State state) {
		switch (state) {
			case CONNECTED: return "Connected";
			case RETRYING: return "Reconnecting";
			case NOT_LINKED: return "Not linked";
			case AUTH_FAILED: return "Link expired";
			case CONNECTING:
			default: return "Connecting";
		}
	}

	static String detail(SyncHealth.Snapshot snapshot, long now) {
		StringBuilder out = new StringBuilder();
		if (snapshot.lastSuccessAt > 0) out.append(relativeAge(now, snapshot.lastSuccessAt));
		if (snapshot.pending > 0) {
			if (out.length() > 0) out.append(" · ");
			out.append(snapshot.pending).append(" queued");
		}
		return out.toString();
	}

	static String relativeAge(long now, long then) {
		long seconds = Math.max(0, (now - then) / 1000);
		if (seconds < 45) return "just now";
		long minutes = seconds / 60;
		if (minutes < 1) return "1m ago";
		if (minutes < 60) return minutes + "m ago";
		long hours = minutes / 60;
		if (hours < 24) return hours + "h ago";
		return (hours / 24) + "d ago";
	}

	static Color color(SyncHealth.State state) {
		switch (state) {
			case CONNECTED: return UIConstants.SUCCESS_COLOR;
			case RETRYING:
			case CONNECTING: return UIConstants.ACCENT_ORANGE;
			default: return UIConstants.ERROR_COLOR;
		}
	}

	/** Same slug rule as the website's playerSlug(). */
	static String profileSlug(String name) {
		String slug = name.trim().toLowerCase(Locale.ENGLISH).replaceAll("\\s+", "-");
		return URLEncoder.encode(slug, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private String profileUrl() {
		String name = profileName;
		return name == null || name.trim().isEmpty() ? websiteUrl + "members" : websiteUrl + "members/" + profileSlug(name);
	}

	private interface UrlSupplier {
		String get();
	}

	private JLabel link(String text, String tooltip, UrlSupplier url) {
		JLabel label = new JLabel(text);
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(UIConstants.ACCENT_BLUE);
		label.setToolTipText(tooltip);
		label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		Clickable.onPress(label, () -> LinkBrowser.browse(url.get()));
		return label;
	}

	private static String escape(String text) {
		return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static final class StatusDot extends JComponent {
		Color color = UIConstants.ACCENT_ORANGE;

		StatusDot() {
			Dimension size = new Dimension(7, 7);
			setPreferredSize(size);
			setMinimumSize(size);
			setMaximumSize(size);
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(color);
			g2.fillOval(0, 0, getWidth(), getHeight());
			g2.dispose();
		}
	}
}
