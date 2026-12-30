# Fluid Preview

Hold a filled bucket and aim at a block. See where the liquid would go, how it would change nearby streams, and what it could wash away. Plan multiple pours without placing any real liquid.

## Use it

Install the Fabric build for Minecraft Java 26.4.1 alongside Fabric API. No server mod is needed. Mod Menu and Cloth Config are optional.

- **K: Add water or lava.** Aim at a valid bucket placement and press K to save it. Add up to 16 different positions, including mixed liquids. Nothing is placed. Look somewhere else to preview another pour alongside the saved ones.
- **U: Clear the plan.** Remove all saved positions. With a supported bucket held, the ordinary single-place preview remains. Both keys can be rebound independently in vanilla Controls or Mod Menu.
- The double diamond marks a saved source. A single large diamond marks the current bucket aim. Small diamonds mark sources formed by the liquid itself. Blue and mint show new and changed water; lava is orange. Supported modded liquids have their own preview tint.
- Red crosses mark vulnerable blocks; an exclamation mark warns that a visible block could catch fire from lava. Labeled solid markers show the predicted rock or ice formed when liquids interact.
- Chevrons follow the current. With at least one saved pour, look at the liquid to trace its route. Switch to another held item to inspect the saved plan without the additional aimed bucket.

Switch to building tools freely. Saved placements stay until you clear them or leave the current world/dimension. The saved forecast remains visible while an additional pour is calculated. A position blocked since you saved it is reported. Moving out of sight of a saved source retains terrain you have actually seen; the HUD marks last-seen information. Return to a viewpoint where the terrain is visible to refresh it. The preview never reads new hidden terrain. F1 hides the display without losing the plan. **Reposition HUD** in Mod Menu lets you drag the summary to a different part of the screen.

## What the forecast means

All saved buckets and the current valid bucket aim are placed in their recorded order before the first predicted liquid tick. A single simulation then settles the flows. Lava uses the dimension's own spread distance, level loss and normal tick delay. Water and lava can form obsidian, cobblestone and stone, and suitable soul soil/blue ice can produce basalt. Water can also become brittle ice beside blue ice. Flammable-block markers are possible ignition risks, not promises that a random tick will ignite a particular block.

Water-source conversion follows the vanilla assumption under **Allow renewable sources**; turn it off if your server disables renewal. Lava-source conversion is normally off; enable **Allow renewable lava sources** if your server uses that rule. Server rules, plugins and the exact random order of real fluid/fire ticks can affect the outcome. A real build with long pauses between bucket placements may follow a different sequence.

Standard modded `FlowingFluid` liquids are supported conservatively when their constant flow parameters, inherited vanilla algorithm, standard registered liquid block and native flow-through tag can be verified without invoking mod-specific world callbacks. Their forecast is marked approximate. Unsupported fluid classes or custom interaction rules are reported rather than silently treated as water. The preview never places blocks or requests server chunks.

An amber corner marks a route cut short by an obstruction, unknown terrain or the survey bounds. **Partial view** means the result is incomplete. Horizontal reach and downward reach are configurable; the survey grows along known liquid paths, including tall waterfalls, up to its shared workload limit. Only loaded, visible terrain or retained last-seen information is considered. Waterlogging, drops, merging streams and washout are included; moving blocks, item collisions, secondary redstone updates and server plugins are not.

## Build and test

Use JDK 25: `./gradlew build` on Linux or `gradlew.bat build` on Windows. The installable JAR is `build/libs/fluid-preview-0.1.4+26.4.1.jar`. Dependency pins are in `gradle.properties` and `versions.csv`.

The test-only probe opens a disposable single-player world. It uses native buckets and actual controls, compares settled water and lava and current directions against vanilla, checks both source-conversion settings and a registered test fluid, and captures the running overlay.

```sh
./gradlew build clientProbeJar
xvfb-run -a python3 scripts/client_smoke.py --minecraft 26.4.1 \
  --jar build/libs/fluid-preview-0.1.4+26.4.1.jar \
  --probe build/libs/fluid-preview-0.1.4+26.4.1-probe.jar --timeout 540
```
