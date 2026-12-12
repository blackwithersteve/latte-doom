# Changes to Woof

`engine/woof` is Woof 16.0.0 (`woof_16.0.0`), modified for Latte Doom in 2026. Changes are marked `LATTE`; most build
only with `LATTE_LIB`. Only the files the library build reads are included. `engine/latte` replaces `i_video.c`,
`i_input.c`, `i_timer.c` and `i_exit.c`; `i_main.c` is left out.

| File | Change |
|---|---|
| `CMakeLists.txt` | `LATTE_LIB`: the library alone |
| `src/CMakeLists.txt` | `latte_doom` shared library with `engine/latte` |
| `src/d_iwad.c` | Base directory from the host |
| `src/d_main.c` | Loop run by the host; view, weapon and bar left to the host; wipe timing; demo bar |
| `src/d_net.c` | Per-tic state dump (`LATTE_DEMO_DUMP`) |
| `src/doomdef.h` | The STEVE setup screen |
| `src/g_game.c` | Host input; console messages; console and host pause; block state after a load; recoil strength; Latte replays |
| `src/g_rewind.c` | Block state after a rewind |
| `src/kf_memory.c` | The host's state in keyframes |
| `src/hu_crosshair.c` | Crosshair size |
| `src/hu_crosshair.h` | Crosshair size |
| `src/i_printf.c` | Log to the console |
| `src/i_sound.c` | Sound and music counters |
| `src/m_cheat.c` | Cheats for the console |
| `src/mn_internal.h` | The STEVE setup screen |
| `src/mn_menu.c` | Menu state, quit and shade for the host; STEVE in OPTIONS |
| `src/mn_setup.c` | HARDWARE tab; crosshair size; recoil strength; Direct + Auto; demo recording mode; settings for the console; the STEVE screen |
| `src/p_map.c` | Move queries; Minecraft blocks as walls, floors, ceilings and cover; Steve's aim and strikes; Direct + Auto; hit kinds for Steve's armour; a thing Steve stands in does not hold him; things have height for Steve's body |
| `src/p_mobj.h` | `latte_id`, the host's thing id |
| `src/p_enemy.c` | Steve's cries to the host; the Archvile's flame for Steve's armour; the dead rising |
| `src/p_inter.c` | Steve's shield, resources, ranks and armour; kills to the host; a level's healing, hurt and rising |
| `src/p_mobj.c` | Host movement; DOOM's pushes owed to the host; pitch limit; block floors; replay aiming; a level's monster health |
| `src/p_pspr.c` | Direct + Auto; recoil strength |
| `src/p_pspr.h` | Recoil strength |
| `src/p_setup.c` | Level counter; a level's numbers |
| `src/p_sight.c` | Minecraft blocks block sight |
| `src/p_spec.c` | Broken animation cycles stay still |
| `src/p_telept.c` | Interpolation across silent teleports; teleports to the host |
| `src/p_tick.c` | Console and host pause; the dead rising |
| `src/p_user.c` | Host turning; eye height under blocks; recoil decay; replay aim |
| `src/r_draw.c` | Fuzz style for the host |
| `src/r_main.c` | Pitch limit; frame pitch for the host; automap walk without drawing |
| `src/r_segs.c` | Automap walk without drawing |
| `src/r_things.c` | Sprite, weapon and crosshair switches; lock on left to the host |
| `src/r_voxel.c` | Lock on left to the host |
| `src/s_sound.c` | Sound request counter |
| `src/st_stuff.c` | Crosshair size |
| `src/st_widgets.c` | Secret message to the console |
| `src/v_video.c` | Shading around the host's view; scaled patches |
| `src/v_patch.c` | PNG palettes under 8 bits |
| `src/v_video.h` | Scaled patches |
| `src/wi_stuff.c` | Steve's tally, altar and pact |
