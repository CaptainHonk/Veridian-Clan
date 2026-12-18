package com.veridian;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.util.ImageUtil;

/** The sidebar panel. Every method runs on the Swing thread. */
class VeridianPanel extends PluginPanel
{
	static final Color GREEN = new Color(0x2f, 0xae, 0x7c);
	static final Color WARN = new Color(0xe8, 0xa3, 0x3d);
	private static final int TEXT_WIDTH = 140;
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);

	private final JPanel body = new JPanel();
	private final JLabel footer = new JLabel();
	private final JButton refresh = new JButton("Refresh");
	private final Timer ticker;
	private final Actions actions;

	/** What the panel's buttons ask the plugin to do. */
	interface Actions
	{
		void refresh();

		void pair(String code);

		void claim(Lookup.Bounty bounty);
	}

	// last good result, kept on screen through failed refreshes
	private String rsn;
	private Lookup last;
	private String ingameTitle;
	private String problem;
	private boolean loading;

	// pairing with Discord, and claims sent this session (bounty id -> line shown under it)
	private String pairedName;
	private String pairMessage;
	private Color pairMessageColor;
	private boolean pairing;
	private final Map<Integer, String> claimText = new HashMap<>();
	private final Map<Integer, Color> claimColor = new HashMap<>();
	private final Map<Integer, Long> claimAt = new HashMap<>();
	/** A finished claim's line here gives way to the clan server's copy after this long. */
	private static final long LOCAL_CLAIM_MS = 3 * 60_000;
	private final JTextField codeField = new JTextField();
	private BufferedImage cardImage;
	private String cardRsn;

	VeridianPanel(Actions actions)
	{
		super(true); // scrolls when the bounty list runs long
		this.actions = actions;
		setLayout(new BorderLayout());
		setBackground(ColorScheme.DARK_GRAY_COLOR);
		setBorder(new EmptyBorder(10, 10, 10, 10));

		JPanel top = new JPanel(new BorderLayout(8, 0));
		top.setOpaque(false);
		top.setBorder(new EmptyBorder(0, 0, 10, 0));
		BufferedImage crest = ImageUtil.loadImageResource(VeridianPlugin.class, "crest.png");
		if (crest != null)
		{
			top.add(new JLabel(new ImageIcon(ImageUtil.resizeImage(crest, 32, 32))), BorderLayout.WEST);
		}
		JLabel title = new JLabel("Veridian");
		title.setFont(FontManager.getRunescapeBoldFont().deriveFont(Font.BOLD, 20f));
		title.setForeground(GREEN);
		top.add(title, BorderLayout.CENTER);
		add(top, BorderLayout.NORTH);

		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		body.setOpaque(false);
		JPanel holder = new JPanel(new BorderLayout());
		holder.setOpaque(false);
		holder.add(body, BorderLayout.NORTH);
		add(holder, BorderLayout.CENTER);

		JPanel bottom = new JPanel(new BorderLayout(0, 6));
		bottom.setOpaque(false);
		bottom.setBorder(new EmptyBorder(10, 0, 0, 0));
		footer.setFont(FontManager.getRunescapeSmallFont());
		footer.setForeground(ColorScheme.LIGHT_GRAY_COLOR.darker());
		refresh.setFocusable(false);
		refresh.addActionListener(e -> actions.refresh());
		codeField.setColumns(9);
		codeField.addActionListener(e -> submitCode());
		bottom.add(footer, BorderLayout.CENTER);
		bottom.add(refresh, BorderLayout.SOUTH);
		add(bottom, BorderLayout.SOUTH);

		ticker = new Timer(30_000, e -> renderFooter());
		ticker.start();
		showLoggedOut();
	}

	void dispose()
	{
		ticker.stop();
	}

	// ------------------------------------------------------------------ state changes

	void showLoggedOut()
	{
		rsn = null;
		last = null;
		ingameTitle = null;
		problem = null;
		loading = false;
		body.removeAll();
		body.add(note("Log in to see renown, rank and open bounties.", null));
		refresh.setVisible(false);
		renderFooter();
		revalidate();
		repaint();
	}

	void showLoading()
	{
		loading = true;
		if (last == null)
		{
			body.removeAll();
			body.add(note("Loading…", null));
			revalidate();
			repaint();
		}
		renderFooter();
	}

	void showProblem(String message)
	{
		loading = false;
		problem = message;
		if (last == null)
		{
			body.removeAll();
			body.add(note(message + " Retrying in 2 minutes.", WARN));
			revalidate();
			repaint();
		}
		refresh.setVisible(true);
		renderFooter();
	}

	void show(String rsn, Lookup lookup, String ingameTitle)
	{
		this.rsn = rsn;
		this.last = lookup;
		this.ingameTitle = ingameTitle;
		this.problem = null;
		this.loading = false;
		for (Lookup.Bounty b : lookup.bounties())
		{
			// once the server has the claim, its state wins over the line left by the Claim button
			if (b.id != null && b.mine != null && ("pending".equals(b.mine.status) || "approved".equals(b.mine.status)) && !claimBusy(b.id))
			{
				clearClaimState(b.id);
			}
		}
		render();
	}

	/** name: who the plugin is paired with, or null when it isn't. */
	void setPaired(String name)
	{
		pairedName = name;
		pairing = false;
		if (name != null)
		{
			codeField.setText("");
			pairMessage = null;
		}
		redraw();
	}

	void setPairMessage(String message, boolean bad)
	{
		pairing = false;
		pairMessage = message;
		pairMessageColor = bad ? WARN : ColorScheme.LIGHT_GRAY_COLOR;
		redraw();
	}

	/** The line under one bounty after Claim. White while sending; any colour but WARN hides its Claim button. */
	void setClaimState(int bounty, String text, Color color)
	{
		claimText.put(bounty, text);
		claimColor.put(bounty, color);
		claimAt.put(bounty, System.currentTimeMillis());
		redraw();
	}

	private void redraw()
	{
		if (last != null)
		{
			render();
		}
	}

	private void submitCode()
	{
		String code = codeField.getText().trim();
		if (!code.isEmpty() && !pairing)
		{
			pairing = true;
			pairMessage = null;
			actions.pair(code);
			redraw();
		}
	}

	/** The renown card picture for one character, or null to show the plain rank text instead. */
	void setCard(String rsn, BufferedImage image)
	{
		cardRsn = rsn;
		cardImage = image;
		redraw();
	}

	void setIngameTitle(String title)
	{
		ingameTitle = title;
		if (last != null)
		{
			render();
		}
	}

	// ------------------------------------------------------------------ drawing

	private void render()
	{
		body.removeAll();
		Lookup.Player p = last.player;
		if (p == null)
		{
			body.add(note(esc(rsn) + " is not on the Veridian roster. A recent name change can cause this; staff can update the roster.", null));
		}
		else
		{
			boolean withCard = cardImage != null && rsn != null && rsn.equals(cardRsn);
			if (withCard)
			{
				body.add(new CardView(cardImage));
				body.add(Box.createVerticalStrut(10));
			}
			body.add(rankCard(p, !withCard));
		}
		body.add(Box.createVerticalStrut(10));
		body.add(bountyCard());
		body.add(Box.createVerticalStrut(10));
		body.add(eventCard());
		if (pairedName == null)
		{
			body.add(Box.createVerticalStrut(10));
			body.add(pairCard());
		}
		refresh.setVisible(true);
		renderFooter();
		revalidate();
		repaint();
	}

	/** headline: rank and total renown, left out when the renown card above already shows them. */
	private JPanel rankCard(Lookup.Player p, boolean headline)
	{
		JPanel card = card();
		if (headline)
		{
			card.add(small("Rank"));
			JLabel rank = new JLabel(p.rank == null ? "Unranked" : p.rank);
			rank.setFont(FontManager.getRunescapeBoldFont().deriveFont(18f));
			rank.setForeground(GREEN);
			card.add(rank);
			card.add(text("<b>" + fmt(p.total) + "</b> renown", Color.WHITE));
			card.add(Box.createVerticalStrut(8));
		}
		if (p.next == null)
		{
			card.add(text("Top rank reached.", ColorScheme.LIGHT_GRAY_COLOR));
		}
		else
		{
			card.add(small("Next rank"));
			StringBuilder s = new StringBuilder("<b>" + esc(p.next) + "</b> at " + fmt(p.nextMin));
			if (p.nextMin != null && p.total != null)
			{
				s.append("<br>").append(fmt(Math.max(0, p.nextMin - p.total))).append(" to go");
			}
			card.add(text(s.toString(), ColorScheme.LIGHT_GRAY_COLOR));
		}

		if (ingameTitle != null)
		{
			card.add(Box.createVerticalStrut(8));
			card.add(small("In-game rank"));
			String due = last.promotionDue(ingameTitle);
			if (due == null)
			{
				card.add(text(esc(ingameTitle), ColorScheme.LIGHT_GRAY_COLOR));
			}
			else
			{
				card.add(text(esc(ingameTitle) + "<br><b>Promotion due: " + esc(due) + ".</b> Staff update in-game ranks.", WARN));
			}
		}
		return card;
	}

	private JPanel bountyCard()
	{
		JPanel card = card();
		card.add(small("Open bounties"));
		if (last.bounties().isEmpty())
		{
			card.add(text("None right now.", ColorScheme.LIGHT_GRAY_COLOR));
			return card;
		}
		boolean first = true;
		for (Lookup.Bounty b : last.bounties())
		{
			if (!first)
			{
				card.add(Box.createVerticalStrut(8));
			}
			first = false;
			// already approved for this player: tagged, details folded away so it isn't done twice
			boolean done = b.mine != null && "approved".equals(b.mine.status);
			card.add(text("<b>" + esc(b.task) + "</b>", done ? ColorScheme.LIGHT_GRAY_COLOR : Color.WHITE));
			String line = (done ? "Done · " : "") + "+" + fmt(b.renown) + " renown";
			if (!done && b.slots != null && b.slots > 1 && b.left != null)
			{
				line += " · " + b.left + " of " + b.slots + " spots left";
			}
			card.add(text(line, GREEN));
			if (!done && b.details != null && !b.details.isEmpty())
			{
				card.add(text(esc(b.details).replace("\n", "<br>"), ColorScheme.LIGHT_GRAY_COLOR));
			}
			addClaimState(card, b);
		}
		return card;
	}

	private static final DateTimeFormatter EVENT_DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);
	private static final DateTimeFormatter EVENT_TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
	private static final long LONG_EVENT_MS = 12L * 60 * 60 * 1000; // bingos and competitions also show when they end

	private JPanel eventCard()
	{
		JPanel card = card();
		card.add(small("Upcoming events"));
		long now = System.currentTimeMillis();
		boolean first = true;
		for (Lookup.Event e : last.events())
		{
			if (e.start == null || e.end == null || e.end <= now)
			{
				continue;
			}
			if (!first)
			{
				card.add(Box.createVerticalStrut(8));
			}
			first = false;
			card.add(text("<b>" + esc(e.title) + "</b>", Color.WHITE));
			String when;
			if (e.start <= now)
			{
				when = "Happening now · ends " + eventTime(e.end, now);
				card.add(text(when, GREEN));
			}
			else
			{
				when = eventTime(e.start, now);
				if (e.end - e.start >= LONG_EVENT_MS)
				{
					when += "<br>Ends " + eventTime(e.end, now);
				}
				card.add(text(when, ColorScheme.LIGHT_GRAY_COLOR));
			}
			StringBuilder more = new StringBuilder();
			if (e.host != null && !e.host.isEmpty())
			{
				more.append("Hosted by ").append(esc(e.host));
			}
			if (e.renown != null && e.renown > 0)
			{
				more.append(more.length() > 0 ? " · " : "").append("+").append(fmt(e.renown)).append(" renown");
			}
			if (more.length() > 0)
			{
				card.add(text(more.toString(), ColorScheme.LIGHT_GRAY_COLOR));
			}
		}
		if (first)
		{
			card.add(text("None scheduled.", ColorScheme.LIGHT_GRAY_COLOR));
		}
		return card;
	}

	/** "Today 7:00 PM", "Tomorrow 1:30 AM" or "Sat, Dec 19 7:00 PM", in this computer's time zone. */
	private static String eventTime(long at, long now)
	{
		ZoneId zone = ZoneId.systemDefault();
		ZonedDateTime t = Instant.ofEpochMilli(at).atZone(zone);
		LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
		LocalDate day = t.toLocalDate();
		String d = day.equals(today) ? "Today" : day.equals(today.plusDays(1)) ? "Tomorrow" : t.format(EVENT_DAY);
		return d + " " + t.format(EVENT_TIME);
	}

	private void clearClaimState(int bounty)
	{
		claimText.remove(bounty);
		claimColor.remove(bounty);
		claimAt.remove(bounty);
	}

	/** The line and button under one bounty: the Claim button's own result first, then the server's. */
	private void addClaimState(JPanel card, Lookup.Bounty b)
	{
		if (b.id == null)
		{
			return;
		}
		// the plugin's own line gives way once the server has the claim, so a deny shows (and Claim returns) right away
		boolean serverHasIt = b.mine != null && ("pending".equals(b.mine.status) || "approved".equals(b.mine.status));
		if (claimText.containsKey(b.id) && !claimBusy(b.id)
			&& (serverHasIt || System.currentTimeMillis() - claimAt.getOrDefault(b.id, 0L) > LOCAL_CLAIM_MS))
		{
			clearClaimState(b.id);
		}
		String line = claimText.get(b.id);
		Color color = claimColor.getOrDefault(b.id, ColorScheme.LIGHT_GRAY_COLOR);
		boolean canClaim = line == null || WARN.equals(color);
		if (line == null && b.mine != null)
		{
			if ("pending".equals(b.mine.status))
			{
				line = "Claim submitted!";
				color = GREEN;
				canClaim = false;
			}
			else if ("approved".equals(b.mine.status))
			{
				canClaim = false; // the "Done" tag on the title says it
			}
			else if ("denied".equals(b.mine.status))
			{
				line = b.mine.reason == null || b.mine.reason.isEmpty() ? "Claim denied." : "Claim denied: " + b.mine.reason;
				color = WARN;
			}
		}
		if (line != null)
		{
			card.add(text(esc(line), color));
		}
		if (pairedName != null && canClaim)
		{
			card.add(Box.createVerticalStrut(4));
			JButton claim = new JButton("Claim");
			claim.setFocusable(false);
			claim.setAlignmentX(Component.LEFT_ALIGNMENT);
			claim.addActionListener(e -> confirmClaim(b));
			card.add(claim);
		}
	}

	/** The Claim button's screenshot or upload is still under way (shown in white). */
	private boolean claimBusy(int bounty)
	{
		return Color.WHITE.equals(claimColor.get(bounty));
	}

	private void confirmClaim(Lookup.Bounty b)
	{
		int answer = JOptionPane.showConfirmDialog(this,
			"Send a screenshot of the game to staff as the claim for \"" + b.task + "\"?",
			"Claim bounty", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
		if (answer == JOptionPane.YES_OPTION)
		{
			actions.claim(b);
		}
	}

	private JPanel pairCard()
	{
		JPanel card = card();
		card.add(small("Discord"));
		card.add(text("Pair to claim bounties. Code from /plugin in Discord.", ColorScheme.LIGHT_GRAY_COLOR));
		card.add(Box.createVerticalStrut(4));
		JPanel row = new JPanel(new BorderLayout(4, 0));
		row.setOpaque(false);
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		JButton pair = new JButton(pairing ? "…" : "Pair");
		pair.setFocusable(false);
		pair.setEnabled(!pairing);
		pair.addActionListener(e -> submitCode());
		row.add(codeField, BorderLayout.CENTER);
		row.add(pair, BorderLayout.EAST);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
		card.add(row);
		if (pairMessage != null)
		{
			card.add(Box.createVerticalStrut(4));
			card.add(text(esc(pairMessage), pairMessageColor));
		}
		return card;
	}

	private void renderFooter()
	{
		String s;
		if (loading)
		{
			s = "Updating…";
		}
		else if (problem != null && last != null)
		{
			s = problem + " Showing the last copy.";
		}
		else if (last != null && last.updatedAt != null)
		{
			s = "Updated " + ago(last.updatedAt) + (last.online ? "" : " (clan bot offline)");
		}
		else
		{
			s = "";
		}
		footer.setText(s.isEmpty() ? "" : "<html><body style='width:" + TEXT_WIDTH + "px'>" + esc(s) + "</body></html>");
	}

	// ------------------------------------------------------------------ pieces

	private static JPanel card()
	{
		JPanel card = new JPanel();
		card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
		card.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		card.setBorder(BorderFactory.createEmptyBorder(8, 10, 10, 10));
		card.setAlignmentX(Component.LEFT_ALIGNMENT);
		return card;
	}

	private static JLabel small(String s)
	{
		JLabel l = new JLabel(s);
		l.setFont(FontManager.getRunescapeSmallFont());
		l.setForeground(ColorScheme.LIGHT_GRAY_COLOR.darker());
		l.setAlignmentX(Component.LEFT_ALIGNMENT);
		return l;
	}

	/** A wrapping label. `html` must already be escaped. */
	private static JLabel text(String html, Color color)
	{
		JLabel l = new JLabel("<html><body style='width:" + TEXT_WIDTH + "px'>" + html + "</body></html>");
		l.setFont(FontManager.getRunescapeFont());
		l.setForeground(color);
		l.setAlignmentX(Component.LEFT_ALIGNMENT);
		l.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
		return l;
	}

	private static JPanel note(String html, Color color)
	{
		JPanel card = card();
		card.add(text(html, color == null ? ColorScheme.LIGHT_GRAY_COLOR : color));
		return card;
	}

	static String esc(String s)
	{
		if (s == null)
		{
			return "";
		}
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
	}

	static String fmt(Integer n)
	{
		return n == null ? "?" : NumberFormat.getIntegerInstance(Locale.ENGLISH).format(n);
	}

	static String day(String iso)
	{
		if (iso == null)
		{
			return null;
		}
		try
		{
			return LocalDate.parse(iso).format(DAY);
		}
		catch (DateTimeParseException e)
		{
			return null;
		}
	}

	static String ago(long millis)
	{
		long mins = Math.max(0, (System.currentTimeMillis() - millis) / 60_000);
		if (mins < 1)
		{
			return "just now";
		}
		if (mins < 60)
		{
			return mins + " min ago";
		}
		long hours = mins / 60;
		if (hours < 48)
		{
			return hours + " h ago";
		}
		return (hours / 24) + " days ago";
	}
}
