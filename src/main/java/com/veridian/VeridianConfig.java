package com.veridian;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup(VeridianPlugin.CONFIG_GROUP)
public interface VeridianConfig extends Config
{
	String PAIRED_KEY = "paired";

	@ConfigItem(
		keyName = PAIRED_KEY,
		name = "Paired with Discord",
		description = "Untick to unpair. Pairing again takes a new code from /plugin."
	)
	default boolean paired()
	{
		return false;
	}
}
