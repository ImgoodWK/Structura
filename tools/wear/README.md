# Connected wear

Matching marks on a face join across shared edges. Coordinates and face orientation keep the pattern stable. Diagonal contact alone leaves a gap. Day and glow graffiti share a silhouette, with irregular splashes and variable coverage.

After a Gradle build, run the following from the repository root in PowerShell with a JDK and the Gradle cache used by that build.

```powershell
.\tools\wear\check.ps1
```

The checks compare all 512 selections in a 3×3 area on six faces, check mixed strengths, and exercise the compiled icon selection with simulated neighbours. The four preview sheets under `build/wear/` omit game lighting. In-game checks for shaders, texture filtering and chunk redraws remain pending.

To regenerate the textures in a separate folder after the checks, run the command below. Append `all graffiti` to regenerate only the two graffiti sets.

```powershell
java "-Djava.awt.headless=true" -Xmx384m -cp build/wear/check BakeWear build/wear/rebaked
```
