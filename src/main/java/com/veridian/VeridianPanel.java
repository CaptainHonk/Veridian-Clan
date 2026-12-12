package com.veridian;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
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

	// last good result, kept on screen through failed refreshes
	private String rsn;
	private Lookup last;
	private String ingameTitle;
	private String problem;
	private boolean loading;

	VeridianPanel(Runnable onRefresh)
	{
		super(true); // scrolls when the bounty list runs long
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
		refresh.addActionListener(e -> onRefresh.run());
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
		render();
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
			body.add(rankCard(p));
		}
		body.add(Box.createVerticalStrut(10));
		body.add(bountyCard());
		refresh.setVisible(true);
		renderFooter();
		revalidate();
		repaint();
	}

	private JPanel rankCard(Lookup.Player p)
	{
		JPanel card = card();
		card.add(small("Rank"));
		JLabel rank = new JLabel(p.rank == null ? "Unranked" : p.rank);
		rank.setFont(FontManager.getRunescapeBoldFont().deriveFont(18f));
		rank.setForeground(GREEN);
		card.add(rank);
		card.add(text("<b>" + fmt(p.total) + "</b> renown", Color.WHITE));
		card.add(text("Tenure " + fmt(p.tenure) + " · Earned " + fmt(p.earned), ColorScheme.LIGHT_GRAY_COLOR));

		card.add(Box.createVerticalStrut(8));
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
			String on = day(p.nextOn);
			if (on != null)
			{
				s.append("<br>").append(on).append(" from tenure alone");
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
			card.add(text("<b>" + esc(b.task) + "</b>", Color.WHITE));
			String line = "+" + fmt(b.renown) + " renown";
			if (b.slots != null && b.slots > 1 && b.left != null)
			{
				line += " · " + b.left + " of " + b.slots + " spots left";
			}
			card.add(text(line, GREEN));
			if (b.details != null && !b.details.isEmpty())
			{
				card.add(text(esc(b.details).replace("\n", "<br>"), ColorScheme.LIGHT_GRAY_COLOR));
			}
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
