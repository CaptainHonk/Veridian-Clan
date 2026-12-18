# Veridian

RuneLite plugin for members of the Veridian clan. A sidebar panel shows:

- the member's renown card, drawn by the clan bot
- clan rank and renown
- the next rank and renown still needed
- the in-game clan rank, flagged when a promotion is due
- open renown bounties, each with a Claim button once the plugin is paired with Discord
- upcoming clan events, in the computer's own time zone

## Pairing

`/plugin` in the clan Discord gives a single-use code that expires in 10 minutes. Entering it in the
panel pairs the plugin with that Discord account. The pairing key is kept in RuneLite's settings;
unticking "Paired with Discord" in the plugin's settings removes it here and on the clan server.

## Claiming a bounty

Claim takes a screenshot of the game window (not the rest of the screen) and sends it to the clan
server as the claim. Staff approve or deny it in Discord, the same as a claim made there.

## Data sent

While logged in, the plugin looks up the logged-in character's name on the Veridian clan server
(`veridian-panel.doctorhonk.workers.dev`) every 2 minutes and when Refresh is pressed, along with the
pairing key when paired. A game screenshot is uploaded only when Claim is pressed and confirmed.
The player's IP address is visible to the server on every request.

Numbers come from the clan's renown sheet through the clan bot and can be a few minutes behind.
