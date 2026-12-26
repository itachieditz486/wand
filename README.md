# Black Hole Wand (Fabric 1.21.11, Java 21)

Build: upload everything (including `.github` and `gradle`) to a new GitHub repo, run Actions → build,
download `blackhole-wand`. Use the jar without `-sources`. Put it in `mods/` with Fabric API.

Get the wand: creative Tools tab, or `/give @s blackhole:black_hole_wand`
- Right-click: launch the black hole. It flies for 4 s, then stops and feeds.
- Sneak + right-click or `/blackhole stop`: remove it.
- `/blackhole radius 10-64` (default 40, about 5 chunks wide).

Destroyed blocks do not come back. Test in a copy of your world.
