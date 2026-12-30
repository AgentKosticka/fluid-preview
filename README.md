# Fluid Preview

Hold a water bucket and aim at a block. See where the water would go, which way an existing stream would turn and whether the pour would wash out your redstone. Nothing is placed.

## Try it

Install the Fabric build for Minecraft Java 26.4.1 alongside Fabric API. No server mod is needed. Mod Menu and Cloth Config are optional.

1. Hold a water bucket and look at the block face where you'd pour. An offhand bucket also works with an empty main hand, a regular pickaxe, sword or stick. Sneak to pour against a chest or repeater instead of opening the chest or changing its delay.
2. Blue is newly wet ground. Mint marks changes to water that's already there. An unchanged river stays unpainted. The white diamond is your proposed source; a red cross marks wire, torches or other blocks directly in the water's path.
3. Press **K** to pin the pour, then point at the water. You can rebind the pin key in Controls or Mod Menu. A bright line follows the predicted surface current until it meets a bank, reaches dry ground, stops, drops or leaves the surveyed area. It isn't an item-trajectory simulator.

## Would a dam help?

With the pour pinned, aim as if you were placing a block and press **Shift + K**. If you rebind either key, use your own sneak and pin keys. You can also bind a separate barrier key. Compare the summary with the unobstructed pour: **Kept dry** counts blocks the water no longer reaches; **New spill** counts blocks it reaches instead. A green check marks a fragile block the barrier would save on a complete survey. If a hidden route could still reach it, the preview shows an amber question mark instead and does not promise dry ground. A block covered by the barrier itself does not count as saved.

Use the same shortcut at the same spot to remove the barrier. If the pin key conflicts with another mod, the preview asks you to rebind it rather than running both actions. A dam at the foot of a waterfall can divert water above your pour. You can try up to 16 barriers. Switch to building blocks to keep just the dam outlines while you put real blocks in place. Using the last block in a stack keeps the outlines. Hold your bucket again. Full blocks the survey can see replace their test barriers. A missing block, slab or fence still counts as a **Test barrier**: the forecast assumes a full wall there. When the last full block is confirmed, **Real terrain** means no test barriers remain. To check a partly built dam as it stands, clear the pin and aim the bucket again. Unpin the source or select an unrelated item to clear the plan. The preview never places blocks or changes the real water.

## Reading the water

- Chevrons show the **current**, not the order in which water arrives. Streams can reinforce each other, turn or meet at a standstill. A small diamond marks a newly formed source.
- On lowered water, a short stroke marks the old waterline; two slashes mark a cell that dries out. A crossed square marks a pour that would turn to brittle ice beside blue ice. A washout stays marked even if the water freezes or later recedes.
- An amber corner marks the edge of a known route. **Partial view** means unseen terrain, another fluid or the survey bounds might change the result. Move for a better view. Unknown space is never treated as empty.
- Two nearby sources can form another one under vanilla's water-source-conversion rule. The preview assumes the normal setting and tells you when it matters. Turn off **Allow renewable sources** in Mod Menu if your server disables it.

## Scope

The preview estimates the settled result of **one water bucket** on stationary terrain. It reads loaded blocks within line of sight, performs its work in small client-thread slices and refreshes while you aim. It doesn't request chunks, place blocks or send mod packets. F1 hides the overlay and suspends the survey.

Waterlogging, drops, merging streams and washout are included. Lava reactions, moving blocks, item collisions, secondary redstone updates and server plugins are not. Existing currents can move while a forecast is being drawn. You can lower the survey's horizontal or vertical reach in Mod Menu.

## Build and test

Use JDK 25: `./gradlew build` on Linux or `gradlew.bat build` on Windows. The installable JAR is `build/libs/fluid-preview-0.1.2+26.4.1.jar`. Dependency pins are in `gradle.properties` and `versions.csv`.

The test-only probe opens a disposable single-player world. It uses real buckets, pin and barrier keys, compares wet cells and current direction against vanilla water ticks, checks both source-conversion settings, and captures the running overlay. It is not part of the installable JAR. CI builds on Linux and Windows; the native client check runs on Linux:

```sh
./gradlew build clientProbeJar
xvfb-run -a python3 scripts/client_smoke.py --minecraft 26.4.1 \
  --jar build/libs/fluid-preview-0.1.2+26.4.1.jar \
  --probe build/libs/fluid-preview-0.1.2+26.4.1-probe.jar
```
