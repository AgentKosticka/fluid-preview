# Fluid Preview

Hold a water bucket and aim at a block. Blue cells show where a single source is predicted to spread. Red marks a block in its path that water would wash away, such as a torch or redstone wire. Move the crosshair to compare another placement without pouring the bucket.

## Try it

Use the Fabric build for Minecraft Java 26.4.1 with Fabric Loader 0.20.1 or later and Fabric API. Install **Mod Menu** and **Cloth Config** if you want to change the overlay. Nothing needs to be installed on a server. Hold the bucket in your main hand, or use an offhand bucket with an empty main hand or an ordinary pickaxe. Crouch to preview a pour against a chest or crafting table without opening it.

- **White outline:** the proposed source.
- **Amber outline or corner:** the route may change outside the visible survey. Another fluid, an obstructed view or the preview range can cut a route short.
- **Arrows** (off by default): which step of the spread reached a block. They aren't an item trajectory.

To test a dam, bind **Pin or clear water source** and **Add or remove test barrier** in Controls or Mod Menu. Pin the source, then aim as if you were placing a block and press the barrier key. Press it again on the same spot to remove the barrier. You can compare up to 16 barriers. Unpin the source or switch away from the bucket to clear the plan. These keys never place anything.

## What it predicts

The solver follows the nearest drops and the seven horizontal steps of water on dry, stationary terrain. Water can fall and then spread across a lower floor. A bottom slab at the bottom of a channel can change which outlet wins. Mod Menu lets you adjust the horizontal range, drop depth, opacity and washout marks.

The preview samples the loaded client world within line of sight. It does not open hidden chunks, change block states or send packets. It stops at existing fluid rather than guessing how several sources would merge. It does not simulate pistons, lava reactions, secondary block updates or server plugins. Put the bucket away to hide it. In a dimension where water evaporates, no stream is drawn.

## Build

With JDK 25, run `./gradlew build` (Windows: `gradlew.bat build`). The installable file is `build/libs/fluid-preview-0.1.1+26.4.1.jar`. The loader, API, Mod Menu and Cloth Config pins are in `gradle.properties` and `versions.csv`.

`./gradlew test` runs the isolated spread fixtures. `./gradlew clientProbeJar` builds a **separate test mod** that starts a disposable creative world and compares the preview with real bucket placement and flow. Do not copy the probe into your regular instance.

The Linux CI job launches the packaged JAR alongside the probe, checks the Cloth screen and pin/barrier keys, then compares predicted wet cells and water levels with vanilla. Windows CI builds and runs the unit tests. On Linux with Xvfb and software graphics installed, run the same client test with:

```sh
./gradlew build clientProbeJar
xvfb-run -a python3 scripts/client_smoke.py --minecraft 26.4.1 \
  --jar build/libs/fluid-preview-0.1.1+26.4.1.jar \
  --probe build/libs/fluid-preview-0.1.1+26.4.1-probe.jar
```
