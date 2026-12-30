# Fluid Preview

Hold a filled bucket and aim at a block. See where the liquid would go, how it would change nearby streams, and what it could wash away. Plan multiple pours without placing any real liquid.

## Use it

Install the Fabric build for Minecraft Java 26.4.1 alongside Fabric API. No server mod is needed. Mod Menu and Cloth Config are optional.

- **K: Toggle a planned pour.** Aim at a valid bucket placement and press K to save it. Press K at that position again to remove just that pour. Add up to 16 positions, including mixed liquids. Nothing is placed. After removing a pour, aim elsewhere to resume the ordinary preview, or press K again to add a pour with the bucket in your hand.
- **U: Clear the plan.** Remove all saved positions. With a supported bucket held, the ordinary single-place preview remains. Use **[** to undo and **]** to redo up to 64 changes, including clearing the whole plan. Undo restores the original liquids and order. The history resets when you leave the world or change dimensions.
- **J: Pour order.** The numbers above saved sources match the list. Use the arrows to move a pour up or down, or **Delete** to remove it. **Done** applies the whole edit. **Cancel** or Escape discards it. Moving a pour before the one that creates its support can leave it blocked. Rebind any of these keys in Controls or Mod Menu.
- The double diamond marks a saved source. A single large diamond marks the current bucket aim. Small diamonds mark sources formed by the liquid itself. Blue and mint show new and changed water; lava is orange. Flow that would settle naturally without a planned pour is drawn more faintly. Supported modded liquids have their own preview tint.
- Red crosses mark vulnerable blocks. The HUD lists the number of each block at risk. Turn on **Compact HUD** in Mod Menu for totals without block names or key hints. An exclamation mark warns that a visible block could catch fire from lava. Labeled solid markers show the predicted rock or ice formed when liquids interact.
- Chevrons follow the current. With at least one saved pour, look at the liquid to trace its route. Switch to another held item to inspect the saved plan without the additional aimed bucket.

Switch to building tools freely. Saved placements stay until removed with K, cleared with U, or you leave the current world/dimension. The saved forecast remains visible while a new calculation is in progress. A small bucket and spinner above the crosshair show when the current forecast is still being calculated. A position blocked since you saved it is reported. Moving out of sight of a saved source retains terrain you have actually seen; the HUD marks last-seen information. Return to a viewpoint where the terrain is visible to refresh it. The preview never reads new hidden terrain. F1 hides the display and disables plan controls until the HUD is visible again. **Reposition HUD** in Mod Menu lets you drag the summary to a different part of the screen.

## What the forecast means

Nearby observed liquids first settle from their current levels, including flowing cells still spreading or draining. The forecast then places the saved buckets and current valid aim in recorded order. By default each pour finishes spreading before the next one starts, including the bucket you are aiming. Turn off **Wait between pours** in Mod Menu for simultaneous placement. If the real-liquid forecast or earlier saved pours form a solid reaction block, aim at its visible face to preview a dependent pour against it. These dependent pours happen after the supporting reaction forms. If the support disappears, that placement is marked unavailable or blocked. Lava uses the dimension's own spread distance, level loss and normal tick delay. Water and lava can form obsidian, cobblestone and stone, and suitable soul soil/blue ice can produce basalt. Water can also become brittle ice beside blue ice. Flammable-block markers are possible ignition risks, not promises that a random tick will ignite a particular block.

Water-source conversion follows the vanilla assumption under **Allow renewable sources**; turn it off if your server disables renewal. Lava-source conversion is normally off; enable **Allow renewable lava sources** if your server uses that rule. Server rules, plugins and the exact random order of real fluid/fire ticks can affect the outcome. Pouring while the previous liquid is still spreading can produce a different result.

Standard modded `FlowingFluid` liquids are supported conservatively when their constant flow parameters, inherited vanilla algorithm, standard registered liquid block and native flow-through tag can be verified without invoking mod-specific world callbacks. Their forecast is marked approximate. Unsupported fluid classes or custom interaction rules are reported rather than silently treated as water. The preview never places blocks or requests server chunks.

An amber corner marks a route cut short by an obstruction, unknown terrain or the survey bounds. **Partial view** means the result is incomplete. Set the starting horizontal and downward reach in Mod Menu. Approach or look at an unfinished visible front of a saved plan to survey farther down the flow, beyond the starting range. The existing overlay stays visible during this work. A hard workload limit still applies. Only loaded, visible terrain or retained last-seen information is considered. Waterlogging, drops, merging streams and washout are included; moving blocks, item collisions, secondary redstone updates and server plugins are not.

## Build and test

Use JDK 25: `./gradlew build` on Linux or `gradlew.bat build` on Windows. The installable JAR is `build/libs/fluid-preview-0.1.7+26.4.1.jar`. Dependency pins are in `gradle.properties` and `versions.csv`.

The test-only probe opens a disposable single-player world. It uses native buckets and actual controls, compares settled water and lava and current directions against vanilla, checks both source-conversion settings and a registered test fluid, and captures the running overlay.

```sh
./gradlew build clientProbeJar
xvfb-run -a python3 scripts/client_smoke.py --minecraft 26.4.1 \
  --jar build/libs/fluid-preview-0.1.7+26.4.1.jar \
  --probe build/libs/fluid-preview-0.1.7+26.4.1-probe.jar --timeout 900
```
