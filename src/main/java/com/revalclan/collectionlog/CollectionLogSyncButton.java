/*
 * Portions of this file are derived from or inspired by the RuneProfile plugin
 * Copyright (c) RuneProfile
 * Licensed under the BSD 2-Clause License
 */
package com.revalclan.collectionlog;

import com.revalclan.notifiers.SyncNotifier;
import com.revalclan.util.ClanMembership;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.MenuAction;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.widgets.JavaScriptCallback;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetType;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.callback.ClientThread;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.util.*;

/**
 * Adds a "Sync Reval" button to the collection log dropdown menu
 * Similar to RuneProfile's implementation, in order to avoid overlapping buttons
 */
@Slf4j
@Singleton
public class CollectionLogSyncButton {
	private static final int DRAW_BURGER_MENU = 7812;
	private static final int FONT_COLOR = 0xFF981F;
	private static final int FONT_COLOR_ACTIVE = 0xFFFFFF;
	private static final String BUTTON_TEXT = "Sync NightLegion";
	private static final int SYNC_DELAY_TICKS = 3; // Wait 3 ticks for search to complete

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private EventBus eventBus;

	@Inject
	private CollectionLogManager collectionLogManager;

	@Inject
	private SyncNotifier syncNotifier;

	@Inject
	private SyncGuide syncGuide;

	@Inject
	private ClanMembership clanMembership;

	private int baseMenuHeight = -1;
	private int lastAttemptedSync = -1;
	private int pendingSyncTick = -1;
	private long pendingSyncAccountHash;
	private int syncGeneration;

	public void startUp() {
		resetPendingSync();
		eventBus.register(this);
	}

	public void shutDown() {
		resetPendingSync();
		eventBus.unregister(this);
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event) {
		if (event.getGameState() == GameState.LOGIN_SCREEN) resetPendingSync();
	}

	private void resetPendingSync() {
		pendingSyncTick = -1;
		lastAttemptedSync = -1;
		baseMenuHeight = -1;
		syncGeneration++;
	}

	@Subscribe
	public void onScriptPreFired(ScriptPreFired event) {
		if (event.getScriptId() != DRAW_BURGER_MENU) {
			return;
		}

		Object[] args = event.getScriptEvent().getArguments();
		int menuId = (int) args[3];

		try {
			addButton(menuId, this::onButtonClick);
		} catch (Exception e) {
			log.debug("Failed to add NightLegion button to menu: {}", e.getMessage());
		}
	}

	private void onButtonClick() {
		syncGuide.disarm();

		// Rate limit: 30 seconds between syncs
		if (lastAttemptedSync != -1 && lastAttemptedSync + 50 > client.getTickCount()) {
			int secondsRemaining = (int) Math.round((lastAttemptedSync + 50 - client.getTickCount()) * 0.6);
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", 
				"NightLegion: Please wait " + secondsRemaining + " seconds before syncing again.", "");
			return;
		}
		lastAttemptedSync = client.getTickCount();

		// Validate clan membership
		if (!clanMembership.isMember()) {
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "NightLegion: You must be in the NightLegion clan to sync.", "");
			return;
		}

		// Clear existing data and trigger collection log scan
		collectionLogManager.clearObtainedItems();

		// Trigger the search to scan all items
		client.menuAction(-1, InterfaceID.Collection.SEARCH_TOGGLE, MenuAction.CC_OP, 1, -1, "Search", null);
		client.runScript(2240);

		client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "NightLegion: Scanning collection log...", "");

		// Schedule the sync after a short delay to allow the search to populate items
		scheduleSync();
	}

	private void scheduleSync() {
		pendingSyncTick = client.getTickCount() + SYNC_DELAY_TICKS;
		pendingSyncAccountHash = client.getAccountHash();
	}

	@Subscribe
	public void onGameTick(GameTick event) {
		if (pendingSyncTick != -1 && (client.getGameState() != GameState.LOGGED_IN
			|| pendingSyncAccountHash != client.getAccountHash())) {
			resetPendingSync();
			return;
		}
		if (pendingSyncTick != -1 && client.getTickCount() >= pendingSyncTick) {
			pendingSyncTick = -1;
			performSync();
		}
	}

	private void performSync() {
		final int generation = ++syncGeneration;
		final long accountHash = client.getAccountHash();
		try {
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", 
				"NightLegion: Sending account data...", "");
			syncNotifier.triggerSync(result -> clientThread.invokeLater((Runnable) () -> {
				if (generation != syncGeneration || client.getGameState() != GameState.LOGGED_IN
					|| accountHash != client.getAccountHash()) return;
				String message;
				switch (result) {
					case SUCCESS: message = "NightLegion: Synced account data successfully!"; break;
					case INCOMPLETE: message = "NightLegion: Sync received, but some data or scoring is incomplete. Please refresh your profile and try again."; break;
					default: message = "NightLegion: Failed to sync. Please try again.";
				}
				client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", message, "");
			}));
		} catch (Exception e) {
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "NightLegion: Failed to sync. Please try again.", "");
		}
	}

	private void addButton(int menuId, Runnable onClick) throws NullPointerException, NoSuchElementException {
		// Don't add button if viewing from POH adventure log (viewing someone else's log)
		boolean isOpenedFromAdventureLog = client.getVarbitValue(VarbitID.COLLECTION_POH_HOST_BOOK_OPEN) == 1;
		if (isOpenedFromAdventureLog) return;

		Widget menu = Objects.requireNonNull(client.getWidget(menuId));
		Widget[] menuChildren = Objects.requireNonNull(menu.getChildren());

		if (baseMenuHeight == -1) {
			baseMenuHeight = menu.getOriginalHeight();
		}

		// Find the last rectangle and text widgets to use as templates
		List<Widget> reversedMenuChildren = new ArrayList<>(Arrays.asList(menuChildren));
		Collections.reverse(reversedMenuChildren);
		
		Widget lastRectangle = reversedMenuChildren.stream()
			.filter(w -> w.getType() == WidgetType.RECTANGLE)
			.findFirst()
			.orElseThrow(() -> new NoSuchElementException("No RECTANGLE widget found in menu"));
		
		Widget lastText = reversedMenuChildren.stream()
			.filter(w -> w.getType() == WidgetType.TEXT)
			.findFirst()
			.orElseThrow(() -> new NoSuchElementException("No TEXT widget found in menu"));

		final int buttonHeight = lastRectangle.getHeight();
		final int buttonY = lastRectangle.getOriginalY() + buttonHeight;

		// Check if button already exists
		final Widget existing = Arrays.stream(menuChildren)
			.filter(w -> w.getText() != null && w.getText().equals(BUTTON_TEXT))
			.findFirst()
			.orElse(null);
		if (existing != null) {
			syncGuide.setSyncButtonWidget(existing);
		} else {
			// Create background rectangle
			final Widget background = menu.createChild(WidgetType.RECTANGLE)
				.setOriginalWidth(lastRectangle.getOriginalWidth())
				.setOriginalHeight(lastRectangle.getOriginalHeight())
				.setOriginalX(lastRectangle.getOriginalX())
				.setOriginalY(buttonY)
				.setOpacity(lastRectangle.getOpacity())
				.setFilled(lastRectangle.isFilled());
			background.revalidate();

			// Create text button
			final Widget text = menu.createChild(WidgetType.TEXT)
				.setText(BUTTON_TEXT)
				.setTextColor(FONT_COLOR)
				.setFontId(lastText.getFontId())
				.setTextShadowed(lastText.getTextShadowed())
				.setOriginalWidth(lastText.getOriginalWidth())
				.setOriginalHeight(lastText.getOriginalHeight())
				.setOriginalX(lastText.getOriginalX())
				.setOriginalY(buttonY)
				.setXTextAlignment(lastText.getXTextAlignment())
				.setYTextAlignment(lastText.getYTextAlignment());
			
			text.setHasListener(true);
			text.setOnMouseOverListener((JavaScriptCallback) ev -> text.setTextColor(FONT_COLOR_ACTIVE));
			text.setOnMouseLeaveListener((JavaScriptCallback) ev -> text.setTextColor(FONT_COLOR));
			text.setAction(0, "Sync collection log to NightLegion");
			text.setOnOpListener((JavaScriptCallback) ev -> onClick.run());
			text.revalidate();
			syncGuide.setSyncButtonWidget(text);
		}

		// Extend menu height to fit new button
		if (menu.getOriginalHeight() <= baseMenuHeight) {
			menu.setOriginalHeight(menu.getOriginalHeight() + buttonHeight);
		}

		menu.revalidate();
		for (Widget child : menuChildren) {
			child.revalidate();
		}
	}
}
