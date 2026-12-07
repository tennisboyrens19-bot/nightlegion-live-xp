package com.revalclan;

import net.runelite.api.clan.ClanMember;
import net.runelite.api.clan.ClanRank;
import net.runelite.api.clan.ClanSettings;
import org.junit.Test;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ClanRosterSnapshotTest {
    @Test
    public void reportsOfflineMembersAndRejectsIncompleteOrForeignSettings() {
        ClanSettings settings = mock(ClanSettings.class);
        ClanMember owner = mock(ClanMember.class);
        ClanMember offline = mock(ClanMember.class);
        when(owner.getName()).thenReturn("Owner");
        when(owner.getRank()).thenReturn(new ClanRank(126));
        when(offline.getName()).thenReturn("Offline");
        when(offline.getRank()).thenReturn(new ClanRank(5));
        when(settings.getName()).thenReturn("NightLegion");
        when(settings.findMember("Owner")).thenReturn(owner);
        when(settings.getMembers()).thenReturn(Arrays.asList(owner, offline));
        Map<String, Object> payload = new HashMap<>();
        PlayerDataCollector.collectClanRoster(payload, settings, "Owner");
        assertEquals(2, ((List<?>) payload.get("clanRoster")).size());
        assertEquals(2, ((Map<?, ?>) payload.get("clanRosterSnapshot")).get("count"));
        payload.clear();
        when(settings.getMembers()).thenReturn(Arrays.asList(owner, null));
        PlayerDataCollector.collectClanRoster(payload, settings, "Owner");
        assertTrue(payload.isEmpty());
        when(settings.getMembers()).thenReturn(Arrays.asList(owner, offline));
        when(settings.getName()).thenReturn("Other");
        PlayerDataCollector.collectClanRoster(payload, settings, "Owner");
        assertTrue(payload.isEmpty());
    }
}
