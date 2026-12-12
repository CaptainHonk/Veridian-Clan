package com.veridian;

import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.swing.JComponent;
import net.runelite.client.ui.PluginPanel;

/** The member's renown card picture, drawn by the clan bot, shrunk to the panel's width. */
class CardView extends JComponent
{
	/** The bot draws the card at twice this width so it stays sharp on scaled displays. */
	static final int WIDTH = PluginPanel.PANEL_WIDTH - 20;

	private final BufferedImage image;
	private final BufferedImage shrunk;

	CardView(BufferedImage image)
	{
		this.image = image;
		this.shrunk = halve(image);
		setAlignmentX(LEFT_ALIGNMENT);
	}

	@Override
	public Dimension getPreferredSize()
	{
		return new Dimension(WIDTH, height(WIDTH));
	}

	@Override
	public Dimension getMaximumSize()
	{
		return getPreferredSize();
	}

	private int height(int w)
	{
		return Math.round((float) w * image.getHeight() / image.getWidth());
	}

	@Override
	protected void paintComponent(Graphics g)
	{
		int w = Math.min(getWidth(), WIDTH);
		int x = (getWidth() - w) / 2;
		Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		// on a scaled display the full picture has the pixels; at 100% the halved one shrinks cleanly
		double scale = g2.getTransform().getScaleX();
		g2.drawImage(scale > 1.25 ? image : shrunk, x, 0, w, height(w), null);
		g2.dispose();
	}

	/** One clean 2:1 step down, so the last shrink to the panel is small and doesn't shimmer. */
	private static BufferedImage halve(BufferedImage src)
	{
		int w = Math.max(1, src.getWidth() / 2);
		int h = Math.max(1, src.getHeight() / 2);
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(src, 0, 0, w, h, null);
		g.dispose();
		return out;
	}
}
