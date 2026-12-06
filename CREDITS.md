# Credits

| Project | Used for | License |
|---|---|---|
| [Woof!](https://github.com/fabiangreffrath/woof) 16.0.0 by Fabian Greffrath, Roman Fomin and contributors | The engine, in `engine/woof` | GPL-2.0-or-later, parts GPL-3.0-or-later |
| [DOOM](https://github.com/id-Software/DOOM) by id Software | The original engine | GPL-2.0-or-later |
| [DOOM Retro](https://github.com/bradharding/doomretro) by Brad Harding | Console behaviour and animation tables | GPL-3.0-or-later |
| [UZDoom](https://github.com/UZDoom/UZDoom) | Reference for the angular clipper, sky walls, sprite clipping, the autoaim cone, shadow maps and ambient occlusion | GPL-3.0-or-later |
| [dsda-doom](https://github.com/kraflab/dsda-doom) | Reference for the angular clipper | GPL-2.0-or-later |
| [Nugget Doom](https://github.com/MrAlaux/Nugget-Doom) by Alaux | Reference for Recoil Strength | GPL-2.0-or-later |
| [earcut](https://github.com/mapbox/earcut) by Mapbox | Sector triangulation, ported to Java | ISC |
| [Fabric](https://fabricmc.net) | Mod loader and API | Apache-2.0 |

Woof builds on Boom, MBF, WinMBF, Chocolate Doom and Crispy Doom. Its files, assets and bundled libraries are credited
in [engine/woof/README.md](engine/woof/README.md#legalese).

Latte Doom 0.30 to 0.75 ran on [Mocha Doom](https://github.com/AXDOOMER/mochadoom).

## Runtime libraries

On Windows these are MSYS2 builds beside the engine library, sources at
[repo.msys2.org/mingw/sources](https://repo.msys2.org/mingw/sources/). On Linux they are linked into it, built from
[engine/linux/sources.txt](engine/linux/sources.txt). License texts: [engine/licenses](engine/licenses).

| Library | Version | License |
|---|---|---|
| SDL | 3.4.22 | Zlib |
| OpenAL Soft | 1.25.2 | LGPL-2.0-or-later |
| libsndfile | 1.2.2 | LGPL-2.1-or-later |
| FLAC | 1.5.0 | BSD-3-Clause |
| libogg | 1.3.6 | BSD-3-Clause |
| libvorbis | 1.3.7 | BSD-3-Clause |
| Opus | 1.6.1 | BSD-3-Clause |
| mpg123 | 1.33.7 | LGPL-2.1-or-later |
| LAME | 4.0 | LGPL-2.0-or-later |
| GNU libiconv (Windows) | 1.19.1 | LGPL-2.1-or-later |
| GCC runtime | 16.2.0 on Windows, 12.3.0 on Linux | GPL-3.0-or-later with the GCC Runtime Library Exception 3.1 |
| mingw-w64 winpthreads (Windows) | 14.0.0 | MIT |
