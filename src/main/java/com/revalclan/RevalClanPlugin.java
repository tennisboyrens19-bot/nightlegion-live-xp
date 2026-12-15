package com.revalclan;

import com.revalclan.delivery.DeliveryOutbox;
import com.revalclan.delivery.SyncHealth;
import com.revalclan.delivery.SyncProblemNotifier;
import com.revalclan.nightlegion.NightLegionAuthentication;
import com.revalclan.api.RevalApiService;
import com.revalclan.combat.KillTracker;
import com.revalclan.collectionlog.CollectionLogManager;
import com.revalclan.collectionlog.CollectionLogSyncButton;
import com.revalclan.collectionlog.SyncGuide;
import com.revalclan.collectionlog.SyncGuideOverlay;
import com.revalclan.events.RegistrationMarksOverlay;
import com.revalclan.playercards.PlayerCardManager;
import com.revalclan.playercards.PlayerCardOverlay;
import com.revalclan.teams.ClanTeamColors;
import com.revalclan.ui.leaguesbingo.LeaguesBingoPanel;
import com.revalclan.notifiers.*;
import com.revalclan.pbs.ClogPersonalBestCapture;
import com.revalclan.session.SessionState;
import com.revalclan.session.SessionStore;
import com.revalclan.session.SessionTracker;
import com.revalclan.util.ClanMembership;
import com.revalclan.ui.RevalPanel;
import com.revalclan.util.AnnouncementService;
import com.revalclan.util.ClanRankIconResolver;
import com.revalclan.util.EventFilterManager;
import com.revalclan.util.RaidPartyTracker;
import com.revalclan.util.SyncStateManager;
import com.revalclan.util.UIAssetLoader;
import com.revalclan.util.WebhookService;
import com.revalclan.util.Worlds;
import com.google.inject.Provides;
import com.google.gson.JsonObject;

import java.awt.image.BufferedImage;

import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.VarClientIntChanged;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import net.runelite.api.events.InteractingChanged;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ClientShutdown;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.util.Text;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;

@Slf4j
@PluginDescriptor(
	name = "NightLegion",
	internalName = "nightlegion",
	legacyDataDirectory = "nightlegion"
)
public class RevalClanPlugin extends Plugin {
	@Inject private Client client;
	@Inject private NightLegionAuthentication nightLegionAuthentication;

	@Inject	private CollectionLogManager collectionLogManager;

	@Inject	private CollectionLogSyncButton syncButton;
	@Inject	private SyncGuide syncGuide;
	@Inject	private SyncGuideOverlay syncGuideOverlay;
	@Inject	private ClanTeamColors clanTeamColors;
	@Inject	private RegistrationMarksOverlay registrationMarksOverlay;
	@Inject	private PlayerCardManager playerCardManager;
	@Inject	private PlayerCardOverlay playerCardOverlay;
	@Inject	private OverlayManager overlayManager;
	@Inject	private ClanRankIconResolver rankIconResolver;

	@Inject	private LootNotifier lootNotifier;
	@Inject	private VarbitNotifier varbitNotifier;

	@Inject	private ClogPersonalBestCapture clogPersonalBestCapture;

	@Inject	private PetNotifier petNotifier;

	@Inject	private QuestNotifier questNotifier;

	@Inject	private LevelNotifier levelNotifier;

	@Inject	private KillCountNotifier killCountNotifier;

	@Inject	private ClueNotifier clueNotifier;

	@Inject	private DiaryNotifier diaryNotifier;

	@Inject	private CombatAchievementNotifier combatAchievementNotifier;

	@Inject	private CollectionNotifier collectionNotifier;

	@Inject	private DeathNotifier deathNotifier;

	@Inject	private DetailedKillNotifier detailedKillNotifier;
	@Inject	private KillTracker killTracker;
	@Inject	private RaidPartyTracker raidPartyTracker;

	@Inject	private EmoteNotifier emoteNotifier;

	@Inject	private ChatNotifier chatNotifier;

	@Inject	private MusicNotifier musicNotifier;

	@Inject	private LeaguesNotifier leaguesNotifier;

	@Inject	private LeaguesSyncNotifier leaguesSyncNotifier;

	@Inject	private LoginNotifier loginNotifier;

	@Inject	private LogoutNotifier logoutNotifier;

	@Inject	private SyncNotifier syncNotifier;

	@Inject	private SessionStore sessionStore;
	@Inject	private SessionState sessionState;
	@Inject	private SessionTracker sessionTracker;
	@Inject	private ClanMembership clanMembership;

	@Inject	private SyncStateManager syncStateManager;

	@Inject	private EventBus eventBus;

	@Inject	private ClientThread clientThread;

	@Inject	private ItemManager itemManager;

	@Inject	private SpriteManager spriteManager;

	@Inject	private EventFilterManager eventFilterManager;

	@Inject	private AnnouncementService announcementService;

	@Inject	private ClientToolbar clientToolbar;

	@Inject	private RevalApiService revalApiService;

	@Inject	private DeliveryOutbox deliveryOutbox;
	@Inject	private WebhookService webhookService;
	@Inject	private SyncHealth syncHealth;
	@Inject	private com.revalclan.api.CompanionApi companionApi;
	@Inject	private SyncProblemNotifier syncProblemNotifier;


	@Inject	private UIAssetLoader uiAssetLoader;

	@Inject	private RevalClanConfig config;

	private RevalPanel revalPanel;
	private NavigationButton navButton;

	private boolean wasLoggedIn = false;
	private boolean pendingLoginNotification = false;


	@Subscribe
	public void onClientShutdown(ClientShutdown event) {
		// Let a graceful exit finish queued session writes (they run off the client thread).
		event.waitFor(sessionTracker.flush());
	}

	@Override
	protected void startUp() throws Exception {
		log.info("NightLegion plugin started!");
		wasLoggedIn = false;
		pendingLoginNotification = false;
		clanMembership.reset();
		sessionStore.initialize(getPluginDirectory());
		// Durable activity delivery: reloads events a previous run never got acknowledged
		deliveryOutbox.useTransport(webhookService);
		deliveryOutbox.start(getPluginDirectory());
		sessionTracker.setOnHeartbeatResponse(this::onChanges);

		clientThread.invoke(() -> {
			if (client.getIndexConfig() == null || client.getGameState().ordinal() < GameState.LOGIN_SCREEN.ordinal()) {
				return false;
			}

			nightLegionAuthentication.capture(client);
			collectionLogManager.parseCacheForCollectionLog();

			// Plugin enabled mid-game: treat it as a login so the session starts now
			// and LOGIN goes out once membership is proven (used to wait for a relog)
			if (client.getGameState() == GameState.LOGGED_IN) {
				onLoggedIn();
				sessionTracker.startSession();
			}

			return true;
		});

		syncButton.startUp();
		overlayManager.add(syncGuideOverlay);

		// Replay sessions the server never acknowledged (crash / X-out / lost response)
		sessionTracker.recoverPersistedSessions(0);

		eventBus.register(lootNotifier);
		eventBus.register(clogPersonalBestCapture);
		eventBus.register(clanTeamColors);

		overlayManager.add(registrationMarksOverlay);
		eventBus.register(playerCardManager);
		overlayManager.add(playerCardOverlay);

		// Initialize and add the side panel
		try {
			revalPanel = new RevalPanel();
			revalPanel.init(revalApiService, client, uiAssetLoader, itemManager, spriteManager, config,
				rankIconResolver);
			revalPanel.getEventsPanel().setLeaguesBingoPanel(injector.getInstance(LeaguesBingoPanel.class));
			revalPanel.attachConnectionStatus(syncHealth);
			revalPanel.attachCompanion(companionApi);
			revalPanel.setOnSyncGuide(() -> {
				syncGuide.arm();
				clientThread.invoke(() -> {
					if (client.getGameState() == GameState.LOGGED_IN) {
						client.addChatMessage(ChatMessageType.GAMEMESSAGE, "",
							"NightLegion: Open your Collection Log - the sync button will be highlighted.", "");
					}
				});
			});
			
			BufferedImage icon = uiAssetLoader.getImage("reval.png");
			
			navButton = NavigationButton.builder()
				.tooltip("NightLegion")
				.icon(icon)
				.priority(1)
				.panel(revalPanel)
				.build();
			
			clientToolbar.addNavigation(navButton);
		} catch (Exception e) {
			log.error("Failed to initialize NightLegion panel", e);
		}
	}

	@Override
	protected void shutDown() throws Exception {
		eventFilterManager.resetSession();
		deliveryOutbox.stop();
		log.info("NightLegion plugin stopped!");
		clanMembership.reset();
		wasLoggedIn = false;

		collectionLogManager.clearObtainedItems();
		syncButton.shutDown();
		overlayManager.remove(syncGuideOverlay);
		if (revalPanel != null) {
			revalPanel.shutDown();
		}

		eventBus.unregister(lootNotifier);
		eventBus.unregister(clogPersonalBestCapture);
		eventBus.unregister(clanTeamColors);
		clanTeamColors.shutDown();
		revalApiService.resetEventsSession();
		overlayManager.remove(registrationMarksOverlay);
		eventBus.unregister(playerCardManager);
		playerCardManager.shutDown();
		overlayManager.remove(playerCardOverlay);

		// Notifier and tracker state belongs to the client thread. In-memory only —
		// the persisted session copy replays at the next startUp/login.
		clientThread.invoke(() -> {
			sessionState.reset();
			sessionTracker.reset();
		});

		announcementService.reset();

		// Remove the side panel
		if (navButton != null) {
			clientToolbar.removeNavigation(navButton);
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged gameStateChanged) {
		diaryNotifier.onGameStateChanged(gameStateChanged);
		raidPartyTracker.onGameStateChanged(gameStateChanged.getGameState());

		switch (gameStateChanged.getGameState()) {
			case LOGGED_IN:
				// LOGGED_IN also follows every region load and reconnect: only a fresh
				// login runs the login hooks, and startSession is a no-op while a
				// session is active — so this opens exactly the post-login and
				// post-hop segments.
				if (!wasLoggedIn) onLoggedIn();
				sessionTracker.startSession();
				break;

			case HOPPING:
				// The next world reloads every skill: never compare its values with this world's
				levelNotifier.reset();
				// Each session is one world: close this segment now, the next LOGGED_IN opens the next
				if (wasLoggedIn) sessionTracker.cutForHop();
				break;

			case LOGIN_SCREEN: {
				// Before the membership cache resets: loot still waiting out its window goes out
				lootNotifier.flushPending();
				collectionLogManager.clearObtainedItems();
				revalApiService.clearCache();
				eventFilterManager.resetSession();
				revalApiService.resetEventsSession();
				boolean wasInClan = clanMembership.isMember();
				clanMembership.reset();
				pendingLoginNotification = false;
				announcementService.reset();
				// Every notifier and tracker drops its per-login buffers together
				sessionState.reset();

				if (wasLoggedIn) {
					if (wasInClan) {
						logoutNotifier.onLogout(sessionTracker.finalizeSession());
					} else {
						// Not proven a member this login: the file waits for a login on this account that proves it
						sessionTracker.finalizeSession();
					}
					wasLoggedIn = false;

					if (revalPanel != null) {
						revalPanel.onLoggedOut();
						revalPanel.setProfileName(null);
					}
				}
				break;
			}

			default:
				break;
		}
	}

	/** Fresh login (or plugin enabled while logged in): LOGIN goes out once membership is proven on a tick. */
	private void onLoggedIn() {
		eventFilterManager.resetSession();
		wasLoggedIn = true;
		collectionLogManager.clearObtainedItems();
		pendingLoginNotification = true;
	}

	@Subscribe
	public void onVarClientIntChanged(VarClientIntChanged event) {
		if (event.getIndex() == VarClientID.ACCOUNT_SUMMARY_PLAYTIME) {
			sessionTracker.onPlaytimeVarcChanged();
		}
	}

	/** Runs once per login, the tick membership is proven. */
	private void onClanValidated() {
		clanTeamColors.startUp();
		eventFilterManager.setOnFiltersApplied(varbitNotifier::syncBaselines);

		// Fetch leagues config if on a seasonal world
		if (Worlds.isSeasonal(client)) {
			leaguesNotifier.fetchConfig();
			leaguesSyncNotifier.onLogin();
		}

		if (pendingLoginNotification) {
			pendingLoginNotification = false;
			loginNotifier.onLogin(this::onChanges);
		}

		// This account is a member: its sessions recorded before we knew can go out now
		sessionTracker.recoverPersistedSessions(client.getAccountHash());

		if (revalPanel != null) {
			revalPanel.onLoggedIn();
			if (client.getLocalPlayer() != null) revalPanel.setProfileName(client.getLocalPlayer().getName());
		}
	}

	private void onChanges(JsonObject response) {
		clientThread.invokeLater(() -> {
			if (!wasLoggedIn || !clanMembership.isMember()) return;
			JsonObject changes = response != null && response.has("changes") && response.get("changes").isJsonObject()
				? response.getAsJsonObject("changes") : null;
			eventFilterManager.onServerVersion(changeVersion(changes, "filters"));
			announcementService.onServerVersion(changeVersion(changes, "notifications"));
		});
	}

	private static String changeVersion(JsonObject changes, String key) {
		if (changes == null || !changes.has(key) || !changes.get(key).isJsonPrimitive()
			|| !changes.get(key).getAsJsonPrimitive().isString()) return null;
		String value = changes.get(key).getAsString();
		return value.isEmpty() ? null : value;
	}

	@Subscribe
	public void onGameTick(GameTick gameTick) {
		nightLegionAuthentication.capture(client);
		// The session and its kill attribution record regardless of clan state — only sending is gated
		sessionTracker.onGameTick();
		killTracker.onGameTick();
		raidPartyTracker.onGameTick();

		// Re-read the clan sources; flips to member exactly once per login
		if (clanMembership.refresh()) onClanValidated();

		if (!clanMembership.isMember()) return;

		// Two volatile reads unless a retry is due; all work happens off-thread
		deliveryOutbox.onTick(client.getAccountHash(), true);
		syncProblemNotifier.onGameTick();

		announcementService.onGameTick();
		lootNotifier.onGameTick();
		varbitNotifier.onGameTick();
		killCountNotifier.onTick();
		diaryNotifier.onGameTick();
		petNotifier.onGameTick();
		leaguesNotifier.onGameTick();
		leaguesSyncNotifier.onGameTick();

		eventFilterManager.onGameTick();

		// Server flagged our fingerprint stale — repair with a full sync. Polled
		// here (not invokeLater from the ack) because a stale ack can arrive on a
		// LOGOUT response: GameTick only fires while logged in, so the repair
		// naturally waits for the next login.
		if (syncStateManager.consumeFullSyncRequest(client.getAccountHash())) {
			syncNotifier.triggerSync();
		}
	}

	/**
	 * Handles collection log script events to track obtained items
	 * Script 4100 fires when collection log opens and for each item
	 */
	@Subscribe
	public void onScriptPreFired(ScriptPreFired preFired) {
		if (!clanMembership.isMember()) return;

		// Collection log popup: can name a pet when no chat line does
		petNotifier.onScript(preFired.getScriptId());

		if (preFired.getScriptId() == 4100) {
			try {
				Object[] args = preFired.getScriptEvent().getArguments();
				if (args == null || args.length < 3) return;

				int itemId = (int) args[1];
				int itemCount = (int) args[2];
				String itemName = itemManager.getItemComposition(itemId).getName();
				collectionLogManager.onCollectionLogItemObtained(itemId, itemCount, itemName);
			} catch (Exception e) {
				log.error("Error capturing collection log item", e);
			}
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage event) {
		// Raid party, practice and death evidence is recorded regardless of clan state
		raidPartyTracker.onChatMessage(event.getType(), event.getMessage());
		if (!clanMembership.isMember()) return;

		// All markup (not only colours) is dropped, as in Reval 2.21.3+.
		String cleanMessage = Text.removeTags(event.getMessage().replace("<br>", " "))
			.replace('\u00A0', ' ').trim();

		ChatMessageType type = event.getType();

		chatNotifier.onChatMessage(type, event.getName(), cleanMessage);

		if (type == ChatMessageType.GAMEMESSAGE ||
			type == ChatMessageType.SPAM ||
			type == ChatMessageType.ENGINE) {
			petNotifier.onChatMessage(cleanMessage);
			lootNotifier.onGameMessage(cleanMessage);
			killCountNotifier.onChatMessage(cleanMessage);
			clueNotifier.onChatMessage(cleanMessage);
			combatAchievementNotifier.onChatMessage(cleanMessage);
			collectionNotifier.onChatMessage(cleanMessage);
			leaguesNotifier.onChatMessage(cleanMessage);
		} else if (type == ChatMessageType.CLAN_MESSAGE) {
			// System broadcasts only (players cannot type these). Raw: since the 18 Nov 2026
			// game update the counts arrive in template tags that removeTags would drop.
			petNotifier.onClanNotification(event.getMessage());
			// The clan's collection log broadcast still marks and reports a new slot when the
			// player switched the personal chat line off (Reval 2.27.1-2.28.1)
			lootNotifier.onClanNotification(event.getMessage());
			collectionNotifier.onClanNotification(event.getMessage());
		}
	}

	@Subscribe
	public void onStatChanged(StatChanged event) {
		sessionTracker.onStatChanged();
		if (!clanMembership.isMember()) return;
		levelNotifier.onStatChanged(event);
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event) {
		if (!clanMembership.isMember()) return;
		questNotifier.onWidgetLoaded(event);
		clueNotifier.onWidgetLoaded(event);
		leaguesSyncNotifier.onWidgetLoaded(event);
	}

	@Subscribe
	public void onActorDeath(ActorDeath event) {
		lootNotifier.onActorDeath(event);
		// A raid's final boss saves the party for an outside-chest claim
		raidPartyTracker.onActorDeath(event);
		// Kills feed the session accumulator regardless of clan state
		KillTracker.KillData kill = killTracker.onActorDeath(event);
		// Archive practice replays bosses on demand, so its kills never count as ordinary kills
		if (kill != null && raidPartyTracker.isArchivePractice()) kill = null;
		if (kill != null) sessionTracker.addKill(kill.npcName);
		if (!clanMembership.isMember()) return;
		deathNotifier.onActorDeath(event);
		if (kill != null) detailedKillNotifier.onKill(kill);
	}

	@Subscribe
	public void onHitsplatApplied(HitsplatApplied event) {
		killTracker.onHitsplatApplied(event);
	}

	@Subscribe
	public void onNpcDespawned(NpcDespawned event) {
		// Not gated on membership: must always evict the accumulator entry
		// so damaged-but-never-died NPCs don't pin memory
		killTracker.onNpcDespawned(event);
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event) {
		if (!clanMembership.isMember()) return;
		emoteNotifier.onMenuOptionClicked(event);
		musicNotifier.onMenuOptionClicked(event);
	}

	@Subscribe
	public void onInteractingChanged(InteractingChanged event) {
		if (!clanMembership.isMember()) return;
		deathNotifier.onInteractingChanged(event);
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event) {
		if (!clanMembership.isMember()) return;
		diaryNotifier.onVarbitChanged(event);
		varbitNotifier.onVarbitChanged(event);
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event) {
		if (!"nightlegion".equals(event.getGroup())) return;

        if ("personalLinkToken".equals(event.getKey())) {
            // Authentication boundary only: replay upstream's existing login path.
            // No new snapshot scheduler, resync event type or refresh loop.
            deliveryOutbox.onCredentialsChanged();
            syncProblemNotifier.reset();
            clientThread.invokeLater(() -> {
                revalApiService.clearCache();
                clanMembership.reset();
                if (revalPanel != null) revalPanel.onLoggedOut();
                if (client.getGameState() == GameState.LOGGED_IN) {
                    nightLegionAuthentication.capture(client);
                    onLoggedIn();
                }
            });
            return;
        }


		if ("hideCompletedItems".equals(event.getKey()) && revalPanel != null) {
			revalPanel.getProfilePanel().rebuild();
		}
	}

	@Provides
	RevalClanConfig provideConfig(ConfigManager configManager) {
		return configManager.getConfig(RevalClanConfig.class);
	}
}


