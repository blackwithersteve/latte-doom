# Latte Doom

The Woof DOOM source port running inside Minecraft, drawn as the world. Minecraft 26.2, Fabric, Windows and Linux x64.

## Building

Both engine libraries, then the mod.

Windows, in an MSYS2 MINGW64 shell with `mingw-w64-x86_64-gcc`, `cmake`, `ninja`, `sdl3`, `openal` and `libsndfile`:

```
engine/build.sh
```

Linux, in Ubuntu 22.04 or WSL 2. The libraries are linked in; it runs on glibc 2.35 or newer:

```
sudo engine/linux/packages.sh
engine/linux/deps.sh
engine/linux/build.sh
```

The mod, with JDK 25:

```
cd mod && ./gradlew build
```

## License

GPL-3.0-or-later. See [CREDITS.md](CREDITS.md) and [LEGAL.md](LEGAL.md).
