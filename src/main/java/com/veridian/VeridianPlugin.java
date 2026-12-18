package com.veridian;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import com.google.inject.Provides;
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
import net.runelite.client.config.ConfigManager;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.task.Schedule;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.DrawManager;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.util.ImageUtil;

@Slf4j
@PluginDescriptor(
	name = "Veridian",
	description = "Renown, rank and open bounties for members of the Veridian clan",
	tags = {"clan", "veridian", "renown", "rank", "bounty"}
)
public class VeridianPlugin extends Plugin implements VeridianPanel.Actions
{
	static final String CONFIG_GROUP = "veridian";
	private static final String TOKEN_KEY = "pairToken";
	private static final String NAME_KEY = "pairName";
	/** Images over this are sent as JPEG instead of PNG. The server takes up to 8 MB. */
	private static final int PNG_LIMIT = 7_500_000;
	private static final long CLAIM_POLL_MS = 3_000;
	private static final int CLAIM_POLLS = 40;
	private static final long CLAIM_SEEN_MS = 30_000;
	private static final Color SENT = new Color(0x4C, 0xC9, 0x6A);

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

	@Inject
	private ConfigManager configManager;

	@Inject
	private DrawManager drawManager;

	@Inject
	private ScheduledExecutorService executor;

	@Provides
	VeridianConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(VeridianConfig.class);
	}

	private VeridianPanel panel;
	private NavigationButton button;

	// touched on the client thread and the http threads
	private volatile String rsn;
	private volatile String ingameTitle;
	private volatile long lastLookup;
	/** Character and card version on screen, so an unchanged card isn't downloaded again. */
	private volatile String cardKey;

	@Override
	protected void startUp()
	{
		panel = new VeridianPanel(this);
		boolean paired = token() != null;
		setPairedSetting(paired);
		panel.setPaired(paired ? configManager.getConfiguration(CONFIG_GROUP, NAME_KEY) : null);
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
		cardKey = null;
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
	@Override
	public void refresh()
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
		String key = token();
		api.lookup(name, key,
			result ->
			{
				if (key != null && Boolean.TRUE.equals(result.pairLost))
				{
					forgetPairing(key);
				}
				else if (key != null && result.paired != null && result.paired.name != null)
				{
					configManager.setConfiguration(CONFIG_GROUP, NAME_KEY, result.paired.name);
					SwingUtilities.invokeLater(() -> p.setPaired(result.paired.name));
				}
				SwingUtilities.invokeLater(() ->
				{
					if (name.equals(rsn))
					{
						p.show(name, result, ingameTitle);
					}
				});
				loadCard(p, name, result.card);
			},
			problem -> SwingUtilities.invokeLater(() ->
			{
				if (name.equals(rsn))
				{
					p.showProblem(problem.message);
				}
			}));
	}

	/** Fetches the renown card picture when its version changed. Http thread. */
	private void loadCard(VeridianPanel p, String name, String version)
	{
		String key = name + "\n" + version;
		if (key.equals(cardKey))
		{
			return;
		}
		cardKey = key;
		if (version == null)
		{
			SwingUtilities.invokeLater(() -> p.setCard(null, null));
			return;
		}
		api.card(name, version,
			image -> SwingUtilities.invokeLater(() ->
			{
				if (name.equals(rsn))
				{
					p.setCard(name, image);
				}
			}),
			problem -> cardKey = null); // try again on the next lookup
	}

	// ------------------------------------------------------------------ pairing

	private String token()
	{
		String t = configManager.getConfiguration(CONFIG_GROUP, TOKEN_KEY);
		return t == null || t.isEmpty() ? null : t;
	}

	/** The server no longer knows this key (unpaired from Discord, or replaced). */
	private void forgetPairing(String key)
	{
		if (key.equals(token()))
		{
			configManager.unsetConfiguration(CONFIG_GROUP, TOKEN_KEY);
			configManager.unsetConfiguration(CONFIG_GROUP, NAME_KEY);
			setPairedSetting(false);
		}
		VeridianPanel p = panel;
		if (p != null)
		{
			SwingUtilities.invokeLater(() ->
			{
				p.setPaired(null);
				p.setPairMessage("Pairing ended. Get a new code with /plugin.", true);
			});
		}
	}

	@Override
	public void pair(String code)
	{
		VeridianPanel p = panel;
		api.pair(code,
			result ->
			{
				configManager.setConfiguration(CONFIG_GROUP, TOKEN_KEY, result.token);
				configManager.setConfiguration(CONFIG_GROUP, NAME_KEY, result.name);
				setPairedSetting(true);
				SwingUtilities.invokeLater(() -> p.setPaired(result.name));
			},
			problem -> SwingUtilities.invokeLater(() -> p.setPairMessage(problem.message, true)));
	}

	/** The settings checkbox mirrors whether a key is stored; unticking it unpairs. */
	private void setPairedSetting(boolean paired)
	{
		if (!Boolean.valueOf(paired).equals(configManager.getConfiguration(CONFIG_GROUP, VeridianConfig.PAIRED_KEY, Boolean.class)))
		{
			configManager.setConfiguration(CONFIG_GROUP, VeridianConfig.PAIRED_KEY, paired);
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!CONFIG_GROUP.equals(event.getGroup()) || !VeridianConfig.PAIRED_KEY.equals(event.getKey()))
		{
			return;
		}
		boolean ticked = Boolean.parseBoolean(event.getNewValue());
		String key = token();
		if (ticked && key == null)
		{
			// pairing only happens with a code in the panel
			setPairedSetting(false);
		}
		else if (!ticked && key != null)
		{
			unpair(key);
		}
	}

	private void unpair(String key)
	{
		configManager.unsetConfiguration(CONFIG_GROUP, TOKEN_KEY);
		configManager.unsetConfiguration(CONFIG_GROUP, NAME_KEY);
		api.unpair(key);
		VeridianPanel p = panel;
		if (p != null)
		{
			SwingUtilities.invokeLater(() -> p.setPaired(null));
		}
	}

	// ------------------------------------------------------------------ claims

	@Override
	public void claim(Lookup.Bounty bounty)
	{
		VeridianPanel p = panel;
		String key = token();
		String character = rsn;
		if (bounty.id == null || p == null)
		{
			return;
		}
		int id = bounty.id;
		if (key == null)
		{
			p.setPaired(null);
			return;
		}
		if (character == null || client.getGameState() != GameState.LOGGED_IN)
		{
			p.setClaimState(id, "Log in to claim.", VeridianPanel.WARN);
			return;
		}
		p.setClaimState(id, "Taking screenshot…", Color.WHITE);
		drawManager.requestNextFrameListener(frame ->
		{
			BufferedImage shot = ImageUtil.bufferedImageFromImage(frame);
			executor.execute(() -> sendClaim(p, key, id, character, shot));
		});
	}

	/** Executor thread. */
	private void sendClaim(VeridianPanel p, String key, int id, String character, BufferedImage shot)
	{
		byte[] bytes;
		String type;
		try
		{
			bytes = encode(shot, "png");
			type = "image/png";
			if (bytes.length > PNG_LIMIT)
			{
				BufferedImage rgb = new BufferedImage(shot.getWidth(), shot.getHeight(), BufferedImage.TYPE_INT_RGB);
				Graphics2D g = rgb.createGraphics();
				g.drawImage(shot, 0, 0, null);
				g.dispose();
				bytes = encode(rgb, "jpg");
				type = "image/jpeg";
			}
		}
		catch (IOException e)
		{
			log.warn("Veridian claim screenshot failed", e);
			SwingUtilities.invokeLater(() -> p.setClaimState(id, "The screenshot could not be taken.", VeridianPanel.WARN));
			return;
		}
		SwingUtilities.invokeLater(() -> p.setClaimState(id, "Sending…", Color.WHITE));
		api.claim(key, id, character, bytes, type,
			started -> pollClaim(p, key, id, started.job, 0),
			problem -> claimFailed(p, key, id, problem));
	}

	private void pollClaim(VeridianPanel p, String key, int id, int job, int tries)
	{
		if (tries >= CLAIM_POLLS)
		{
			SwingUtilities.invokeLater(() -> p.setClaimState(id, "Claim submitted! The clan bot is offline, so staff see it when it is back.", SENT));
			return;
		}
		executor.schedule(() -> api.claimStatus(key, job,
			status ->
			{
				if ("done".equals(status.status))
				{
					SwingUtilities.invokeLater(() -> p.setClaimState(id, "Claim submitted!", SENT));
					// look again once the clan server has the claim, so a quick deny shows without waiting for the timer
					executor.schedule(this::refreshOnTimer, CLAIM_SEEN_MS, TimeUnit.MILLISECONDS);
				}
				else if ("failed".equals(status.status) || "unknown".equals(status.status))
				{
					SwingUtilities.invokeLater(() -> p.setClaimState(id, status.message == null ? "The claim was refused." : status.message, VeridianPanel.WARN));
				}
				else
				{
					pollClaim(p, key, id, job, tries + 1);
				}
			},
			problem -> claimFailed(p, key, id, problem)), CLAIM_POLL_MS, TimeUnit.MILLISECONDS);
	}

	private void claimFailed(VeridianPanel p, String key, int id, VeridianClient.Problem problem)
	{
		if (problem.unpaired)
		{
			forgetPairing(key);
		}
		SwingUtilities.invokeLater(() -> p.setClaimState(id, problem.message, VeridianPanel.WARN));
	}

	private static byte[] encode(BufferedImage image, String format) throws IOException
	{
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		if (!ImageIO.write(image, format, out))
		{
			throw new IOException("no writer for " + format);
		}
		return out.toByteArray();
	}
}
