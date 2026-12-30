# Fluid Preview

[![Modrinth downloads](https://img.shields.io/modrinth/dt/5ZOd0SsY?logo=modrinth&label=Downloads&color=00af5c)](https://modrinth.com/mod/fluid-preview)
[![Modrinth version](https://img.shields.io/modrinth/v/5ZOd0SsY?logo=modrinth&label=Version)](https://modrinth.com/mod/fluid-preview/versions)
[![Build](https://github.com/AgentKosticka/fluid-preview/actions/workflows/build.yml/badge.svg)](https://github.com/AgentKosticka/fluid-preview/actions/workflows/build.yml)
[![Fabric](https://img.shields.io/badge/Fabric-26.4.1-dbd0b4)](https://fabricmc.net/use/installer/)
![Client only](https://img.shields.io/badge/Environment-Client%20only-4078c0)
![All rights reserved](https://img.shields.io/badge/License-All%20rights%20reserved-lightgrey)

Aim a bucket at a block to see where water or lava would flow before you pour. Test a water channel, check whether a lava pour will meet a source or a stream, or see which torches a spill could wash away. Your world stays unchanged.

[![A saved pour crossing two drops in a dry stone channel](https://cdn.modrinth.com/data/5ZOd0SsY/images/0385cd06ef791889826a4d0dafcf63b6e96a52e4.webp)](https://modrinth.com/mod/fluid-preview/gallery)

*One saved pour crosses two drops in the stone channel. The blue overlay and arrows show the forecast; the channel itself is still dry.*

## Plan a pour

- **Hold a bucket and aim.** Chevrons show the current, crosses mark blocks at risk of washout, and an exclamation mark warns where lava could start a fire.
- **K** saves a pour at the target. Press K there again to remove just that pour. Save up to 16, then switch away from the bucket to inspect the plan.
- **J** opens the pour order. Move a bucket up or down to see how the outcome changes. Each one settles before the next unless you turn off **Wait between pours**.
- **U** clears the plan. **[** and **]** undo and redo changes, including clearing.

Only loaded terrain you can see or have seen contributes to the forecast. A partial preview stops at unknown terrain. Standard modded liquids with supported flow rules are approximate; server plugins, custom fluid rules and random fire ticks can change the outcome. [Forecast details](docs/MECHANICS.md).

## Installation

[**Download on Modrinth**](https://modrinth.com/mod/fluid-preview/versions). For Minecraft Java 26.4.1 with Fabric Loader 0.20.1+ and [Fabric API](https://modrinth.com/mod/fabric-api). No server install.

[Mod Menu](https://modrinth.com/mod/modmenu) and [Cloth Config](https://modrinth.com/mod/cloth-config) add the in-game settings screen, including HUD position and compact mode.

## Build from source

Use JDK 25 and `./gradlew build` (`gradlew.bat build` on Windows). The production JAR is in `build/libs/`. See [testing and release instructions](TESTING.md).

AI tools assisted with implementing and reviewing code, and refining project text. All rights reserved.
