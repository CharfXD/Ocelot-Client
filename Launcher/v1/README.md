# Ocelot Launcher

A Java Swing launcher for Minecraft 26.2 with Fabric Loader 0.20.1. It installs
the Ocelot Client 1.0.0 mod and Fabric API 0.161.0+26.2 into a separate instance,
and can search for and install compatible mods, resource packs, and shaders from
Modrinth.

## Requirements

- Java 25 or newer
- A Microsoft account that owns Minecraft: Java Edition

The launcher does not bundle Minecraft or account credentials. Microsoft access
tokens are kept in memory for the current app session; the configured client ID
is stored in `~/.ocelot-launcher/launcher.properties` (or the equivalent home
directory on your operating system).

## Run

From this directory (PowerShell users can use `.\gradlew.bat`):

```sh
./gradlew run
```

To create and run a self-contained executable JAR:

```sh
./gradlew build
java -jar build/libs/ocelot-launcher-1.0.0.jar
```

To build a runnable distribution, use `./gradlew installDist`. Launch it with
`build/install/ocelot-launcher/bin/ocelot-launcher` (or the `.bat` script on
Windows).

Create a Microsoft identity application that supports personal Microsoft
accounts, enable public-client flows, and copy its application (client) ID.
In the Play tab, enter that ID and select
**Sign in with Microsoft**. Complete the device sign-in in your browser, then
choose **Install and Play**. The first launch downloads Minecraft and Fabric
files and can take several minutes. The separate instance and its game log are
stored in `~/.ocelot-launcher/`.

The Modrinth tab searches projects compatible with Minecraft 26.2. Mods are
filtered to Fabric; resource packs and shaders are filtered by game version.
Installed files are stored in the instance's `mods`, `resourcepacks`, and
`shaderpacks` folders and can be removed from the Installed tab. Shader packs
also require a compatible in-game shader loader to take effect.
