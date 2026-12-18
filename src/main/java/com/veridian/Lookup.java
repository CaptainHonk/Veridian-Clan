package com.veridian;

import java.util.Collections;
import java.util.List;

/**
 * What the Veridian server sends back for one character: their renown and rank, the rank ladder,
 * the open bounties and the upcoming clan events. Filled in by Gson.
 */
class Lookup
{
	Long updatedAt;
	boolean online;
	Player player;
	List<Rank> ladder;
	List<Bounty> bounties;
	List<Event> events;
	/** Who the plugin is paired with; only sent when the plugin sent its key. */
	Paired paired;
	/** Version of this player's renown card picture, or null when the clan bot hasn't drawn one. */
	String card;
	/** True when the key the plugin sent is no longer valid. */
	Boolean pairLost;

	static class Paired
	{
		String name;
		String rsn;
	}

	static class Player
	{
		String rsn;
		String rank;
		Integer total;
		Integer tenure;
		Integer earned;
		Integer days;
		String next;
		Integer nextMin;
		String nextOn;
	}

	static class Rank
	{
		String name;
		Integer min;
		/** The in-game clan title for this rank, when it has one. */
		String title;
	}

	static class Bounty
	{
		Integer id;
		String task;
		Integer renown;
		String details;
		Integer slots;
		Integer left;
		String posted;
		/** This player's latest claim on it; only sent when the plugin is paired. */
		Claim mine;
	}

	static class Event
	{
		Integer id;
		String title;
		/** Start and end, in epoch milliseconds. */
		Long start;
		Long end;
		String host;
		Integer renown;
	}

	static class Claim
	{
		String status;
		String reason;
	}

	List<Rank> ladder()
	{
		return ladder == null ? Collections.emptyList() : ladder;
	}

	List<Bounty> bounties()
	{
		return bounties == null ? Collections.emptyList() : bounties;
	}

	List<Event> events()
	{
		return events == null ? Collections.emptyList() : events;
	}

	/** Position of a rank on the ladder by name or in-game title, or -1. */
	int indexOf(String rankOrTitle)
	{
		if (rankOrTitle == null)
		{
			return -1;
		}
		List<Rank> l = ladder();
		for (int i = 0; i < l.size(); i++)
		{
			Rank r = l.get(i);
			if (rankOrTitle.equalsIgnoreCase(r.name) || (r.title != null && rankOrTitle.equalsIgnoreCase(r.title)))
			{
				return i;
			}
		}
		return -1;
	}

	/**
	 * The rank to promote to in game, or null when the in-game rank already matches (or is higher, or isn't a
	 * renown rank at all, like staff and donor ranks).
	 */
	String promotionDue(String ingameTitle)
	{
		if (player == null || player.rank == null)
		{
			return null;
		}
		int earned = indexOf(player.rank);
		int ingame = indexOf(ingameTitle);
		if (earned < 0 || ingame < 0 || ingame >= earned)
		{
			return null;
		}
		return player.rank;
	}
}
