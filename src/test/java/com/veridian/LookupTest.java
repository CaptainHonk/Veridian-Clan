package com.veridian;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import com.google.gson.Gson;
import org.junit.Test;

public class LookupTest
{
	private static final String JSON = "{\"updatedAt\":1765265000000,\"online\":true,"
		+ "\"player\":{\"rsn\":\"Captain Honk\",\"rank\":\"Vanguard\",\"total\":700,\"tenure\":690,\"earned\":10,"
		+ "\"next\":\"Templar\",\"nextMin\":1000,\"nextOn\":\"2027-05-01\"},"
		+ "\"ladder\":[{\"name\":\"Protector\",\"min\":0,\"title\":\"Protector\"},{\"name\":\"Warden\",\"min\":400,\"title\":\"Warden\"},"
		+ "{\"name\":\"Vanguard\",\"min\":650,\"title\":\"Vanguard\"},{\"name\":\"Veridium\",\"min\":2000,\"title\":null}],"
		+ "\"bounties\":[{\"id\":4,\"task\":\"Kill Zuk\",\"renown\":15,\"details\":\"\",\"slots\":2,\"left\":1}]}";

	private final Lookup lookup = new Gson().fromJson(JSON, Lookup.class);

	@Test
	public void reads()
	{
		assertEquals("Vanguard", lookup.player.rank);
		assertEquals(1, lookup.bounties().size());
		assertEquals(Integer.valueOf(1), lookup.bounties().get(0).left);
	}

	@Test
	public void promotionDueWhenInGameRankIsLower()
	{
		assertEquals("Vanguard", lookup.promotionDue("Warden"));
		assertEquals("Vanguard", lookup.promotionDue("warden"));
	}

	@Test
	public void noPromotionWhenMatchingHigherOrNotARenownRank()
	{
		assertNull(lookup.promotionDue("Vanguard"));
		assertNull(lookup.promotionDue("Veridium"));
		assertNull(lookup.promotionDue("Administrator"));
		assertNull(lookup.promotionDue(null));
	}

	@Test
	public void timeAndNumbers()
	{
		assertEquals("May 1, 2027", VeridianPanel.day("2027-05-01"));
		assertNull(VeridianPanel.day("soon"));
		assertEquals("1,000", VeridianPanel.fmt(1000));
		assertEquals("a &lt;b&gt; &amp;", VeridianPanel.esc("a <b> &"));
	}
}
