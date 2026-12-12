package com.veridian;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/** Starts RuneLite with the Veridian plugin loaded. Run with the gradle "run" task. */
public class VeridianPluginTest
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(VeridianPlugin.class);
		RuneLite.main(args);
	}
}
