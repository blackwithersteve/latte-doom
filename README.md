# Latte Doom

The Woof DOOM source port running inside Minecraft, drawn as the world. Minecraft 26.2, Fabric, Windows x64.

## Building

MSYS2 with `mingw-w64-x86_64-gcc`, `cmake`, `ninja`, `sdl3`, `openal` and `libsndfile`, and JDK 25. In an MSYS2 MINGW64
shell:

```
engine/build.sh
cd mod && ./gradlew build
```

The jar is written to `mod/build/libs/`.

## License

GPL-3.0-or-later. See [CREDITS.md](CREDITS.md) and [LEGAL.md](LEGAL.md).
