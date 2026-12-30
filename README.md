# Fluid Preview

Hold a water bucket and aim at a block. See where the water would go, how it would change nearby streams, and what it could wash away. Plan multiple pours without placing any real water.

## Use it

Install the Fabric build for Minecraft Java 26.4.1 alongside Fabric API. No server mod is needed. Mod Menu and Cloth Config are optional.

- **K: Add water.** Aim at a valid bucket placement and press K to save it. Add up to 16 different positions. Nothing is placed. Look somewhere else to preview another pour alongside the saved ones.
- **U: Clear saved water.** Remove all the saved positions. With a bucket held, the ordinary single-place preview remains. Both keys can be rebound independently in vanilla Controls or Mod Menu.
- The double diamond marks a saved source. A single large diamond marks the current bucket aim. Small diamonds mark new sources created by the water itself. Blue is newly wet ground; mint marks changes to existing water.
- Red crosses mark vulnerable blocks. Chevrons follow the current; with at least one saved pour, look at the water to trace a predicted surface route. Switch to another held item to inspect the saved plan without the additional aimed bucket.

Switch to your building tools freely. Saved water placements are retained across movement and tools until you clear them or leave the current world/dimension. A position that has been blocked since you saved it is reported, not poured through. A distant or hidden placement remains saved but is outside the current survey. F1 hides the display and suspends the survey without losing the plan. **Reposition HUD** in Mod Menu lets you drag the summary to a different part of the screen.

## What the forecast means

All saved buckets and the current valid bucket aim are placed in their recorded order **before the first predicted water tick**. One combined simulation then follows the water until it settles. This lets two separate pours feed one another, including joining a running stream or forming additional sources. A real build with long pauses between bucket placements may follow a different sequence.

An amber corner marks a route cut short by an obstruction, unknown terrain or the survey bounds. **Partial view** means the result is incomplete. Move closer or change your viewpoint to survey more of the plan. The preview reads only known, loaded, visible blocks within 32 blocks of your eye; it never requests hidden terrain or places blocks. Horizontal and vertical survey reach apply around each proposed placement. A shared capped workload is spread over client ticks.

Waterlogging, drops, merging streams and washout are included. Water-source conversion follows the vanilla assumption under **Allow renewable sources**; turn it off if your server disables renewal. A crossed square marks water that would turn to brittle ice beside blue ice. Lava reactions, moving blocks, item collisions, secondary redstone updates and server plugins are not modeled.

## Build and test

Use JDK 25: `./gradlew build` on Linux or `gradlew.bat build` on Windows. The installable JAR is `build/libs/fluid-preview-0.1.3+26.4.1.jar`. Dependency pins are in `gradle.properties` and `versions.csv`.

The test-only probe opens a disposable single-player world. It uses native buckets and actual controls, compares settled water and current directions against vanilla with source conversion on and off, and captures the running overlay.

```sh
./gradlew build clientProbeJar
xvfb-run -a python3 scripts/client_smoke.py --minecraft 26.4.1 \
  --jar build/libs/fluid-preview-0.1.3+26.4.1.jar \
  --probe build/libs/fluid-preview-0.1.3+26.4.1-probe.jar
```
