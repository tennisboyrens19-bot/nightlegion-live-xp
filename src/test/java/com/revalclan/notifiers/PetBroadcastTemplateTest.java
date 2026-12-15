package com.revalclan.notifiers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Clan broadcasts became text templates in the 2026-11-18 game update (Reval 2.26.2). */
public class PetBroadcastTemplateTest
{
	@Test
	public void templateNumbersArePrintedAndTagsDropped()
	{
		String raw = "<col=ef1020>Rng Raaxy</col> feels something weird sneaking into <switch>their</switch> backpack: "
			+ "Rocky at <int_0=8028397><int_0:spacer> XP.";
		assertEquals("Rng Raaxy feels something weird sneaking into their backpack: Rocky at 8,028,397 XP.",
			PetNotifier.expandBroadcast(raw));
	}

	@Test
	public void plainBroadcastsAreUnchanged()
	{
		assertEquals("King Triton has a funny feeling like he's being followed: Orion at 147 completions.",
			PetNotifier.expandBroadcast("King Triton has a funny feeling like he's being followed: Orion at 147 completions."));
	}

	@Test
	public void nonBreakingSpacesAndLineBreaksBecomeSpaces()
	{
		assertEquals("A B<br>C".replace(' ', ' ').replace("<br>", " "), PetNotifier.clean("A B<br>C"));
	}
}
