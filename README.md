# AntiDupe

Finds duplicated items, tells you which copy is the fake, and logs exactly how it was duped.

## Installation

1. Download `AntiDupe-1.1.0.jar` and drop it into your server's `plugins/` folder.
2. Start (or restart) the server. `plugins/AntiDupe/config.yml` is created on first start.
3. Edit the config if you want, then run `/antidupe reload` or restart.

**Requirements:** Paper (or a Paper fork such as Purpur/Pufferfish) **1.21.x**, Java 21+. No other plugins are required. Folia is not supported.

## What it does

Every unstackable item (tools, armor, shulker boxes, totems, elytra, ...) quietly gets an invisible unique ID. If the same ID ever shows up in two places at once, that is a dupe. AntiDupe then:

- logs both locations and the last actions of the players involved to `plugins/AntiDupe/dupes.log`, so you can see **how** it was duped,
- alerts staff in chat (optional),
- optionally deletes the duplicate copy.

To avoid false alarms, a duplicate is only reported if a second snapshot a few ticks later still finds the same ID in two slots. Normal moves, relogs and plugin GUIs do not trigger it. It also flags illegal stacks (for example 127 diamonds in one slot).

## Commands

| Command | What it does |
|---|---|
| `/antidupe scan [player]` | Scan one player, or everyone online, right now |
| `/antidupe recent [n]` | Show the last `n` dupes found since startup |
| `/antidupe activity <player>` | Show a player's recent recorded actions |
| `/antidupe untag` | Remove AntiDupe IDs from the items in your inventory (for saving kits) |
| `/antidupe reload` | Reload `config.yml` |

Alias: `/ad`

## Permissions

| Permission | Default | Description |
|---|---|---|
| `antidupe.admin` | op | Use `/antidupe` |
| `antidupe.alert` | op | Get dupe alerts in chat |
| `antidupe.bypass` | op | Never scanned |

## Configuration

Key options in `config.yml` (all documented in the file):

- `scan-interval-seconds`: how often inventories are scanned (default `10`)
- `action`: `LOG` (only log, the copy gets a new ID) or `REMOVE` (log and delete the copy)
- `check-illegal-stacks`: flag stacks above their max size
- `track-only` / `ignore`: limit which materials are tracked
- `ignore-worlds`: worlds to skip (kit, duel or minigame worlds that hand out copies)
- `retag-creative-clones`: creative middle-click clones get a fresh ID
- `external-id-keys`: IDs other plugins already put on items. AntiDupe reads them and only logs, never deletes
- `confirm-delay-ticks`, `repeat-alert-minutes`: false-alarm and spam control

## FAQ

**Will it break my custom items?** Items from other plugins are never modified unless you turn on `tag-custom-items`.

**Does it work with Bedrock / Geyser?** It only reads normal Java inventories, so yes.

**I use creative-mode kits.** Put the kit world in `ignore-worlds`, or give builders `antidupe.bypass`.

**Performance?** One pass over online players every 10 seconds by default. Raise `scan-interval-seconds` on very large servers.

## Support, source and licence

- Authors: MaxJumper_ and Casual_DAViD
- Licence: MIT (see `LICENSE`). Source: https://github.com/Maxjumper940/AntiDupe
- Found a bug? Open an issue on the project's Issues link, with your server version and the console error.

## Build

```
mvn package
```

The jar is written to `target/`.
