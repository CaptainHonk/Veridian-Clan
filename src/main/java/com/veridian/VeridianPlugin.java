package com.veridian;

import java.awt.image.BufferedImage;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Player;
import net.runelite.api.clan.ClanMember;
import net.runelite.api.clan.ClanSettings;
import net.runelite.api.clan.ClanTitle;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.task.Schedule;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.ImageUtil;

@Slf4j
@PluginDescriptor(
	name = "Veridian",
	description = "Renown, rank and open bounties for members of the Veridian clan",
	tags = {"clan", "veridian", "renown", "rank", "bounty"}
)
public class VeridianPlugin extends Plugin
{
	/** Name of the clan in game. In-game ranks from any other clan are ignored. */
	static final String CLAN_NAME = "Veridian";
	/** A refresh button press is ignored if the last lookup started less than this long ago. */
	private static final long MIN_GAP_MS = 10_000;

	@Inject
	private Client client;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private VeridianClient api;

	private VeridianPanel panel;
	private NavigationButton button;

	// touched on the client thread and the http threads
	private volatile String rsn;
	private volatile String ingameTitle;
	private volatile long lastLookup;

	@Override
	protected void startUp()
	{
		panel = new VeridianPanel(this::refreshNow);
		BufferedImage icon = ImageUtil.loadImageResource(VeridianPlugin.class, "sidebar.png");
		button = NavigationButton.builder()
			.tooltip("Veridian")
			.icon(icon)
			.priority(7)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(button);
		rsn = null;
		ingameTitle = null;
		lastLookup = 0;
	}

	@Override
	protected void shutDown()
	{
		clientToolbar.removeNavigation(button);
		panel.dispose();
		button = null;
		panel = null;
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			rsn = null;
			ingameTitle = null;
			VeridianPanel p = panel;
			if (p != null)
			{
				SwingUtilities.invokeLater(p::showLoggedOut);
			}
		}
	}

	@Subscribe
	public void onGameTick(GameTick tick)
	{
		Player me = client.getLocalPlayer();
		String name = me == null ? null : me.getName();
		if (name == null || name.isEmpty())
		{
			return;
		}
		String title = readClanTitle(name);
		boolean newName = !name.equals(rsn);
		boolean newTitle = !Objects.equals(title, ingameTitle);
		rsn = name;
		ingameTitle = title;
		if (newName)
		{
			lookup(name);
		}
		else if (newTitle)
		{
			VeridianPanel p = panel;
			SwingUtilities.invokeLater(() -> p.setIngameTitle(title));
		}
	}

	/** The character's in-game clan rank title, or null when they aren't in the Veridian clan. Client thread. */
	private String readClanTitle(String name)
	{
		ClanSettings clan = client.getClanSettings();
		if (clan == null || clan.getName() == null || !clan.getName().toLowerCase(Locale.ROOT).contains(CLAN_NAME.toLowerCase(Locale.ROOT)))
		{
			return null;
		}
		ClanMember member = clan.findMember(name);
		if (member == null || member.getRank() == null)
		{
			return null;
		}
		ClanTitle title = clan.titleForRank(member.getRank());
		return title == null ? null : title.getName();
	}

	@Schedule(period = 2, unit = ChronoUnit.MINUTES, asynchronous = true)
	public void refreshOnTimer()
	{
		String name = rsn;
		if (name != null && client.getGameState() == GameState.LOGGED_IN)
		{
			lookup(name);
		}
	}

	/** The panel's refresh button. Swing thread. */
	private void refreshNow()
	{
		String name = rsn;
		if (name != null && System.currentTimeMillis() - lastLookup >= MIN_GAP_MS)
		{
			lookup(name);
		}
	}

	private void lookup(String name)
	{
		lastLookup = System.currentTimeMillis();
		VeridianPanel p = panel;
		if (p == null)
		{
			return;
		}
		SwingUtilities.invokeLater(p::showLoading);
		api.lookup(name,
			result -> SwingUtilities.invokeLater(() ->
			{
				if (name.equals(rsn))
				{
					p.show(name, result, ingameTitle);
				}
			}),
			problem -> SwingUtilities.invokeLater(() ->
			{
				if (name.equals(rsn))
				{
					p.showProblem(problem);
				}
			}));
	}
}
