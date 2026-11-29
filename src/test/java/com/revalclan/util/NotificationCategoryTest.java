package com.revalclan.util;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.google.gson.Gson;
import com.revalclan.RevalClanConfig;
import com.revalclan.api.RevalApiService;
import com.revalclan.api.announcements.AnnouncementsResponse;
import com.revalclan.api.notifications.NotificationsResponse;
import com.revalclan.api.notifications.NotificationsResponse.Notification;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.runelite.api.Client;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

public class NotificationCategoryTest {
	private static final Gson GSON = new Gson();

	private static Notification note(int id, String title, String message, String metadataJson) {
		return GSON.fromJson("{\"id\":" + id + ",\"title\":" + GSON.toJson(title) + ",\"message\":" + GSON.toJson(message)
			+ (metadataJson == null ? "" : ",\"metadata\":" + metadataJson) + "}", Notification.class);
	}

	@Test
	public void explicitServerCategoryWins() {
		assertEquals(NotificationCategory.BINGO, NotificationCategory.classify(note(1, "Points", "x", "{\"category\":\"bingo\"}")));
		assertEquals(NotificationCategory.CLAN_DROP, NotificationCategory.classify(note(1, "", "", "{\"category\":\"CLAN_DROP\"}")));
	}

	@Test
	public void unknownFutureCategoryFallsBackToInference() {
		assertEquals(NotificationCategory.POINTS,
			NotificationCategory.classify(note(1, "NightLegion points updated", "You earned 5 points.", "{\"category\":\"hologram\",\"awards\":[]}")));
	}

	@Test
	public void legacyRowsAreClassifiedFromExistingFields() {
		assertEquals(NotificationCategory.POINTS, NotificationCategory.classify(
			note(1, "NightLegion points updated", "Current RSN earned 25 points.", "{\"eventType\":\"LOOT\",\"awards\":[]}")));
		assertEquals(NotificationCategory.PROMOTION, NotificationCategory.classify(note(2, "Promotion ready", "You qualify for Sergeant", null)));
		assertEquals(NotificationCategory.BINGO, NotificationCategory.classify(note(3, "Bingo", "Tile B4 approved", null)));
		assertEquals(NotificationCategory.EVENT, NotificationCategory.classify(note(4, "Skill of the Week", "starts in 1 hour", null)));
		assertEquals(NotificationCategory.ANNOUNCEMENT, NotificationCategory.classify(note(5, "Welcome", "Hello", null)));
	}

	@Test
	public void mutedCategoriesAreAcknowledgedButNotShownAndBurstsAreCapped() throws Exception {
		Set<String> muted = new HashSet<>();
		muted.add("notifyPoints");
		RevalClanConfig config = (RevalClanConfig) Proxy.newProxyInstance(RevalClanConfig.class.getClassLoader(),
			new Class<?>[]{RevalClanConfig.class}, (proxy, method, args) -> {
				if (method.getName().equals("maxNotificationsPerBatch")) return 2;
				if (method.getReturnType() == boolean.class) return !muted.contains(method.getName());
				return null;
			});
		ChatMessageManager chat = mock(ChatMessageManager.class);
		FakeApi api = new FakeApi();
		AnnouncementService service = new AnnouncementService();
		inject(service, "revalApiService", api);
		inject(service, "chatMessageManager", chat);
		inject(service, "config", config);
		inject(service, "client", Proxy.newProxyInstance(Client.class.getClassLoader(), new Class<?>[]{Client.class},
			(proxy, method, args) -> 42L));
		for (int i = 0; i < 5; i++) service.onGameTick();
		assertEquals(1, api.responses.size());

		List<Notification> batch = new ArrayList<>();
		batch.add(note(1, "NightLegion points updated", "earned 5", "{\"category\":\"points\"}"));
		for (int i = 2; i <= 6; i++) batch.add(note(i, "Bingo", "Tile " + i + " approved", "{\"category\":\"bingo\"}"));
		Map<String, Object> data = new HashMap<>();
		data.put("version", "v9");
		data.put("notifications", batch);
		Map<String, Object> envelope = new HashMap<>();
		envelope.put("status", "success");
		envelope.put("data", data);
		api.responses.get(0).accept(GSON.fromJson(GSON.toJson(envelope), NotificationsResponse.class));

		ArgumentCaptor<QueuedMessage> shown = ArgumentCaptor.forClass(QueuedMessage.class);
		verify(chat, times(3)).queue(shown.capture());
		assertTrue(shown.getAllValues().get(0).getRuneLiteFormattedMessage().contains("Tile 2"));
		assertTrue(shown.getAllValues().get(1).getRuneLiteFormattedMessage().contains("Tile 3"));
		assertTrue("burst is summarised", shown.getAllValues().get(2).getRuneLiteFormattedMessage().contains("+3 more updates"));
		for (QueuedMessage message : shown.getAllValues()) assertFalse(message.getRuneLiteFormattedMessage().contains("earned 5"));
		assertEquals("all six acknowledged, including the muted one", 6, api.acked.size());
	}

	private static void inject(Object target, String name, Object value) throws Exception {
		Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(target, value);
	}

	private static class FakeApi extends RevalApiService {
		final List<Consumer<NotificationsResponse>> responses = new ArrayList<>();
		final List<Integer> acked = new ArrayList<>();
		FakeApi() { super(null, new Gson()); }
		@Override public void fetchAnnouncements(Consumer<AnnouncementsResponse> ok, Consumer<Exception> error) {}
		@Override public void fetchNotifications(long account, Consumer<NotificationsResponse> ok, Consumer<Exception> error) {
			responses.add(ok);
		}
		@Override public void acknowledgeNotifications(long account, List<Integer> ids,
			Consumer<com.revalclan.api.notifications.NotificationAckResponse> ok, Consumer<Exception> error) {
			acked.addAll(ids);
		}
	}
}
