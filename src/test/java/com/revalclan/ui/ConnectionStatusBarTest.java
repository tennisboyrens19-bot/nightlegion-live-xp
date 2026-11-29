package com.revalclan.ui;

import static org.junit.Assert.*;

import com.revalclan.delivery.SyncHealth;
import com.revalclan.ui.components.ConnectionStatusBar;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import javax.swing.SwingUtilities;
import org.junit.Test;

public class ConnectionStatusBarTest {
	private static Object call(String name, Class<?>[] types, Object... args) throws Exception {
		Method method = ConnectionStatusBar.class.getDeclaredMethod(name, types);
		method.setAccessible(true);
		return method.invoke(null, args);
	}

	private static String age(long now, long then) throws Exception {
		return (String) call("relativeAge", new Class<?>[]{long.class, long.class}, now, then);
	}

	@Test
	public void relativeAgeIsCompact() throws Exception {
		assertEquals("just now", age(100_000, 90_000));
		assertEquals("1m ago", age(100_000, 100_000 - 50_000));
		assertEquals("12m ago", age(10_000_000, 10_000_000 - 12 * 60_000));
		assertEquals("3h ago", age(100_000_000, 100_000_000 - 3 * 3_600_000));
		assertEquals("2d ago", age(1_000_000_000, 1_000_000_000 - 49 * 3_600_000L));
		assertEquals("clock skew never shows negative ages", "just now", age(0, 5_000));
	}

	@Test
	public void profileSlugMatchesTheWebsite() throws Exception {
		// Website: encodeURIComponent(name.trim().toLocaleLowerCase("en").replace(/\s+/g, "-"))
		assertEquals("iron-zezima", call("profileSlug", new Class<?>[]{String.class}, " Iron  Zezima "));
		assertEquals("a_b-c", call("profileSlug", new Class<?>[]{String.class}, "A_b-C"));
	}

	@Test
	public void rendersHeadlessAndFollowsHealth() throws Exception {
		System.setProperty("java.awt.headless", "true");
		SyncHealth health = new SyncHealth();
		ConnectionStatusBar[] bar = new ConnectionStatusBar[1];
		SwingUtilities.invokeAndWait(() -> {
			bar[0] = new ConnectionStatusBar(health, "https://nightlegion-web.vercel.app");
			bar[0].setSize(225, 60);
			bar[0].doLayout();
		});
		health.setPending(2);
		health.recordFailure(System.currentTimeMillis(), 503, null);
		SwingUtilities.invokeAndWait(() -> {});
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(bar[0].getToolTipText().contains("2 event(s) saved"));
			BufferedImage image = new BufferedImage(225, 60, BufferedImage.TYPE_INT_ARGB);
			bar[0].paint(image.getGraphics());
			bar[0].dispose();
		});
	}
}
