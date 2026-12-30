# Test and release Fluid Preview

Use JDK 25: `./gradlew build` on Linux or `gradlew.bat build` on Windows. The installable JAR is `build/libs/fluid-preview-0.1.7+26.4.1.jar`. Dependency pins are in `gradle.properties` and `versions.csv`.

The test-only probe opens a disposable single-player world. It uses native buckets and actual controls, compares settled water and lava and current directions against vanilla, checks both source-conversion settings and a registered test fluid, and captures the running overlay.

```sh
./gradlew build clientProbeJar
xvfb-run -a python3 scripts/client_smoke.py --minecraft 26.4.1 \
  --jar build/libs/fluid-preview-0.1.7+26.4.1.jar \
  --probe build/libs/fluid-preview-0.1.7+26.4.1-probe.jar --timeout 900
```

## Publish a version

1. Set the mod and game versions in `gradle.properties`. Check the Fabric pins in `versions.csv`.
2. Push the release commit to master and wait for both build jobs to pass. Use a stable tag matching the source, e.g. `v0.1.7+26.4.1`, then publish a GitHub Release against that tag. Do not attach a JAR.
3. The publish workflow rebuilds the tag, runs the test suite, launches the packaged JAR in a disposable local Minecraft world, then uploads only the production JAR to Modrinth. It adds the verified Modrinth version link to the GitHub release notes. The dependency list comes from the Fabric manifest.
4. To retry, dispatch **Publish GitHub release to Modrinth** on master with the same tag. An existing version is reused only when its file, hash, dependencies and compatibility match. A conflicting version fails the job instead of replacing files.

The repository Actions secret `MODRINTH_TOKEN` needs project/version read access and permission to create versions. The publish job never passes the token into Gradle, Minecraft or the test harness.
