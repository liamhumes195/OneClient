# OneClient Neo 0.1.0 (unofficial)
Client-only preview for Minecraft 1.21.1, NeoForge 21.1.268 and Java 21.
Copy the JAR into the instance mods directory while the game is closed. Remove it to uninstall.

The menu adapts Polyfrost OneClient c2b2bff with its logo rendered to PNG and native Minecraft widgets. Vanilla menu opens the normal title screen including Realms. Other title screen replacements may conflict. The Modrinth check adapts 35ef679 and only sends mod hashes after confirmation. It shows available versions for recognized mods. Use Packwiz to manage installs. No Fabric bundle installer, PolyPlus, cosmetics or auto-updates are included.

Build from the fork root with JDK 21 and Gradle 8.14.3 using
`gradle -p neoforge clean test build`. For a development client use
`gradle -p neoforge runClient`. The original root build targets other loaders.
The preview was compiled directly with Eclipse ECJ 3.40 on Java 21 against the official mapped Minecraft client, NeoForge universal and dependencies. The Gradle path and in-game behavior are untested.

GPL-3.0. See LICENSE.md in the fork root. Changes by the liamhumes195 fork.
