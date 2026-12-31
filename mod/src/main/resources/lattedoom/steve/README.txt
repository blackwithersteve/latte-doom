Steve's configs

Every .json here is a config. default.json is the mod's own and is written out at every start.
A config of yours holds only what differs from it; "base": "name" lays it over another config first.
Pick one in Woof's options: STEVE, CONFIG. The pick is kept for each WAD and holds from the next level.
A config named like a WAD (mywad.json for mywad.wad), or the lump LATSTEVE inside the WAD, is taken for that
WAD until another is picked. The file comes before the lump.
In co-op the server's folder is used. The lump only works in single player.

Laid over the default
  tables                              a table of the same name replaces
  mining, monsters, pickups, trees    the config's rules are tried first; the first that matches is the one
  every other part                    key by key; a list as a whole
  cases                               after the default's

Rules
  "when": { "map": ["MAP0*", "E1M8"], "skill": [4, 5] }    only there
  "add": true                                              on top, the rules below are still tried
  "mineable": false                                        a surface that is not mined

Entries
  "item": "minecraft:iron_sword[enchantments={sharpness:2}]"    as in /give, any mod's
  "table": "name"
  "loot_table": "minecraft:chests/simple_dungeon"
  "nothing": true
  "count": 2 or [1, 3]
  "weight"    for a table that gives one entry
  "chance"    for "pick": "all" and for "drops"
  "looting": true, "fortune": true
  "kind"      arrows, food, finds or a word of your own, for a card's gift

Names
  monster    zombieman shotgun_guy chaingunner imp demon spectre lost_soul cacodemon hell_knight baron_of_hell
             arachnotron pain_elemental revenant mancubus arch_vile spider_mastermind cyberdemon wolfenstein_ss
             commander_keen
  pickup     clip box_of_bullets shells box_of_shells rocket box_of_rockets cell cell_pack backpack chainsaw
             shotgun super_shotgun chaingun rocket_launcher plasma_rifle bfg9000 other_ammo other_weapon
  tree       big_tree burnt_tree

Commands
  /latte config reload                 reads the files again, names the files in effect and every problem
  /latte config look                   the surface under the crosshair and the rule that takes it
  /latte config test <name> [times]    rolls a monster, pickup, tree or texture and prints the totals

A config is read when a level starts. After a reload the drops, the mining, the altar and the cards hold at once;
what DOOM plays by (the rules, a card's burden, the ranks, the score screen's levels and items) from the next level.
A broken entry is skipped and named, the rest loads. A config gives items, levels and numbers; it runs no commands.
