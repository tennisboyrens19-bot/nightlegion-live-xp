package com.revalclan.notifiers;

import com.google.gson.JsonObject;
import com.revalclan.RevalClanConfig;
import com.revalclan.delivery.DeliveryOutbox;
import com.revalclan.session.SessionScoped;
import com.revalclan.session.SessionState;
import com.revalclan.util.ClanMembership;
import com.revalclan.util.EventFilterManager;
import com.revalclan.util.ScreenshotService;
import com.revalclan.util.WebhookService;
import com.revalclan.util.Worlds;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.game.ItemManager;

import net.runelite.client.util.Text;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Inject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Base class for all notification types (loot, death, pets, etc.)
 */
@Slf4j
public abstract class BaseNotifier implements SessionScoped {
	/** Every notifier joins the logout/stop lifecycle at injection (ported from Reval 2.23.6). */
	@Inject final void registerSessionState(SessionState state) { state.register(this); }

	/** Client thread: drop per-login buffers. Notifiers with state override this. */
	@Override public void reset() {}

	@Inject protected Client client;

	@Inject protected WebhookService webhookService;

	@Inject protected RevalClanConfig config;

	@Inject protected EventFilterManager filterManager;

	@Inject protected ClanMembership clanMembership;
	
	@Inject protected ItemManager itemManager;

	@Inject protected ScreenshotService screenshotService;

	@Inject protected DeliveryOutbox outbox;

	/** The game's new collection log slot announcement; group "item" is the item name. */
	protected static final Pattern COLLECTION_LOG_PATTERN = Pattern.compile(
		"New item added to your collection log: (?<item>.+)",
		Pattern.CASE_INSENSITIVE
	);

	/**
	 * The clan's new collection log slot broadcast, after {@link #expandBroadcast}. Unlike the
	 * personal line above, players cannot switch it off for themselves.
	 */
	protected static final Pattern CLAN_COLLECTION_LOG_PATTERN = Pattern.compile(
		"^(?<user>[\\w -]+?) received a new collection log item: (?<item>.+?)(?: \\([\\d,]+/[\\d,]+\\))?\\.?$",
		Pattern.CASE_INSENSITIVE
	);

	private static final Pattern INT_SET = Pattern.compile("<(int_\\d+)=(-?\\d+)>");
	private static final Pattern INT_GET = Pattern.compile("<(int_\\d+)(:spacer)?>");

	/**
	 * Since the 2026-11-18 game update clan broadcasts are text templates: numbers are set and
	 * printed through tags ("at <int_0=5107><int_0:spacer> levels") and the pronoun is a
	 * switch tag. Print the numbers like the client does, drop the other tags and the double
	 * spaces they leave behind. (Reval 2.26.2+.)
	 */
	static String expandBroadcast(String raw) {
		if (raw == null) return "";
		Map<String, Long> ints = new HashMap<>();
		Matcher set = INT_SET.matcher(raw);
		while (set.find()) ints.put(set.group(1), Long.parseLong(set.group(2)));
		Matcher get = INT_GET.matcher(set.replaceAll(""));
		StringBuffer out = new StringBuffer();
		while (get.find()) {
			Long value = ints.get(get.group(1));
			String text = value == null ? "" : get.group(2) != null ? String.format(Locale.ROOT, "%,d", value) : value.toString();
			get.appendReplacement(out, text);
		}
		get.appendTail(out);
		return clean(out.toString()).replaceAll("\\s+", " ");
	}

	protected static String clean(String text) {
		return text == null ? "" : Text.removeTags(text.replace("<br>", " ")).replace('\u00A0', ' ').trim();
	}

	/** The item's name, or {@code fallback} when its composition is missing or unreadable. */
	protected String itemName(int itemId, String fallback) {
		try {
			ItemComposition composition = itemManager.getItemComposition(itemId);
			return composition != null ? composition.getName() : fallback;
		} catch (Exception e) {
			return fallback;
		}
	}

	protected boolean isLocalPlayer(String name) {
		if (client.getLocalPlayer() == null) return false;
		String playerName = client.getLocalPlayer().getName();
		return playerName != null && Text.toJagexName(name).equalsIgnoreCase(Text.toJagexName(playerName));
	}

	/**
	 * Achievements and drops that must never be lost: persisted and retried
	 * until acknowledged. High-frequency telemetry (per-NPC kills, varbits,
	 * emotes, music, consumed items) and seasonal events stay one-shot.
	 */
	static final Set<String> DURABLE_EVENT_TYPES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
		"LOOT", "PET", "COLLECTION", "COMBAT_ACHIEVEMENT", "LEVEL", "QUEST",
		"CLUE", "DIARY", "KILL_COUNT", "DEATH")));

	/**
	 * Check if this notifier should be active
	 * @return true if the notifier is enabled and conditions are met
	 */
	public abstract boolean isEnabled();

	/**
	 * Get the event type identifier for this notifier
	 * @return Event type string (e.g., "LOOT", "DEATH", "PET")
	 */
	protected abstract String getEventType();

	/**
	 * Clan-membership gate applied before every send — the cached per-login
	 * answer, so a hop's channel drop or a closed clan channel never swallows
	 * an event. Notifiers whose event fires after the login screen resets the
	 * cache (LOGOUT) override this; their callers gate on the previous answer.
	 */
	protected boolean passesClanCheck() {
		return clanMembership.isMember();
	}

	protected void sendNotification(Map<String, Object> data) {
		sendNotification(getEventType(), data, null);
	}

	/**
	 * Send, optionally handing the parsed JSON response to the consumer.
	 * Consumer runs on the HTTP thread — must not touch the client.
	 */
	protected void sendNotification(Map<String, Object> data, Consumer<JsonObject> onResponse) {
		sendNotification(getEventType(), data, onResponse);
	}

	protected void sendNotification(Map<String, Object> data, Consumer<JsonObject> onResponse,
		Consumer<Exception> onFailure) {
		if (!passesClanCheck()) {
			onFailure.accept(new IllegalStateException("Clan membership not confirmed"));
			return;
		}
		addEventMetadata(getEventType(), data, true);
		webhookService.sendDataAsync(data, null, onResponse, onFailure);
	}

	/** The one send primitive behind the two overloads above. */
	private void sendNotification(String eventType, Map<String, Object> data, Consumer<JsonObject> onResponse) {
		if (!passesClanCheck()) return;
		addEventMetadata(eventType, data, true);
		// Acknowledged flows (login, sync) own their recovery; only fire-and-forget goes durable.
		if (onResponse == null && submitDurable(eventType, data, null)) return;
		webhookService.sendDataAsync(data, onResponse);
	}

	/** True when the outbox took ownership of the event. */
	private boolean submitDurable(String eventType, Map<String, Object> data, byte[] screenshot) {
		if (outbox == null || !DURABLE_EVENT_TYPES.contains(eventType)) return false;
		return outbox.submit(eventType, client.getAccountHash(), data, screenshot) != null;
	}

	/**
	 * Send without the inventory and equipment snapshots. For events that are a
	 * number or a name rather than a thing the player is holding (a varbit
	 * value, an item that was used up), the containers are dead weight — and a
	 * varbit can tick every 30 seconds for the length of a game.
	 */
	protected void sendCompactNotification(String eventType, Map<String, Object> data) {
		if (!passesClanCheck()) return;
		addEventMetadata(eventType, data, false);
		webhookService.sendDataAsync(data, null);
	}

	/**
	 * Captures a screenshot of the current game frame, then sends the
	 * notification with the image as its own request part (plain JSON when the
	 * capture failed).
	 * @param data The notification data
	 */
	protected void sendNotificationWithScreenshot(Map<String, Object> data) {
		if (!passesClanCheck()) return;
		addEventMetadata(getEventType(), data, true);

		// accountHash was stamped on the client thread; the capture completes elsewhere.
		long accountHash = client.getAccountHash();
		String eventType = getEventType();
		screenshotService.captureScreenshot()
			.thenAccept(screenshot -> {
				if (outbox != null && DURABLE_EVENT_TYPES.contains(eventType)
					&& outbox.submit(eventType, accountHash, data, screenshot) != null) return;
				webhookService.sendDataAsync(data, screenshot, null);
			});
	}

	/**
	 * Adds standard event metadata (type, timestamp, location, inventory, etc.) to the data map.
	 * Must be called on the game thread where client access is safe.
	 */
	protected void addEventMetadata(String eventType, Map<String, Object> data, boolean includeContainers) {
		data.put("eventType", eventType);
		data.put("eventTimestamp", System.currentTimeMillis());
		data.put("accountHash", client.getAccountHash());
		data.put("username", getPlayerName());
		data.put("world", client.getWorld());
		data.put("worldFlags", Worlds.flagNames(client));
		
		if (client.getLocalPlayer() != null) {
			WorldPoint wp = client.getLocalPlayer().getWorldLocation();
			data.put("worldX", wp.getX());
			data.put("worldY", wp.getY());
			data.put("plane", wp.getPlane());
			data.put("regionId", wp.getRegionID());
		}
		
		if (includeContainers) {
			data.put("inventory", getInventoryData());
			data.put("equipment", getEquippedItems());
		}
	}

	/**
	 * Get the player's name
	 */
	protected String getPlayerName() {
		if (client.getLocalPlayer() != null) return client.getLocalPlayer().getName();
		return "Unknown";
	}
	
	/**
	 * Get player's equipped items using the equipment ItemContainer
	 */
	protected List<Map<String, Object>> getEquippedItems() {
		return getItemContainerData(94); // Equipment container
	}
	
	/**
	 * Get player's inventory data
	 */
	protected List<Map<String, Object>> getInventoryData() {
		return getItemContainerData(93); // Inventory container
	}
	
	/**
	 * Get items from a specific ItemContainer
	 * @param containerId The container ID (93=inventory, 94=equipment)
	 */
	private List<Map<String, Object>> getItemContainerData(int containerId) {
		List<Map<String, Object>> items = new ArrayList<>();
		
		ItemContainer container = client.getItemContainer(containerId);
		if (container == null) return items;
		
		Item[] containerItems = container.getItems();
		if (containerItems == null) return items;
		
		for (int i = 0; i < containerItems.length; i++) {
			Item item = containerItems[i];
			
			// Skip empty slots
			if (item.getId() <= 0 || item.getQuantity() <= 0) continue;
			
			Map<String, Object> itemData = new HashMap<>();
			itemData.put("id", item.getId());
			itemData.put("quantity", item.getQuantity());
			itemData.put("gePrice", itemManager.getItemPrice(item.getId()));
			itemData.put("slot", i);
			
			try {
				ItemComposition itemComp = itemManager.getItemComposition(item.getId());
				if (itemComp != null) {
					itemData.put("name", itemComp.getName());
				} else {
					itemData.put("name", "Unknown");
				}
			} catch (Exception e) {
				itemData.put("name", "Unknown");
			}
			
			items.add(itemData);
		}
		
		return items;
	}
}
