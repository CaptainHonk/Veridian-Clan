# Veridian

RuneLite plugin for members of the Veridian clan. A sidebar panel shows:

- clan rank and renown (tenure and earned)
- the next rank, renown still needed, and the date tenure alone reaches it
- the in-game clan rank, flagged when a promotion is due
- open renown bounties

## Data sent

While logged in, the plugin looks up the logged-in character's name on the Veridian clan server
(`veridian-panel.doctorhonk.workers.dev`) every 2 minutes and when Refresh is pressed. The character
name and the player's IP address are the only things sent. Nothing is uploaded from the game.

Numbers come from the clan's renown sheet through the clan bot and can be a few minutes behind.
