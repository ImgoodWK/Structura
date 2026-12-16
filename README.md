# Structura

**0.93.0-dev** · [中文手册](docs/manual/0.93.0-dev/zh_CN.md) · [English manual](docs/manual/0.93.0-dev/en_US.md)

These guides cover the development build. The source version on this branch is 0.76.11. [Earlier manual resources](https://github.com/ImgoodWK/Structura/tree/ec78efc084c4bd14726b62f4ff659c0ef6fa3a0b/src/main/resources/assets/structura/manual) remain available.

**HD building materials for Minecraft 1.7.10 — 120 blocks, procedurally generated 64× textures with labPBR normals, emissive lighting, self-connecting pipes and configurable decorative panels.**

Structura is a decoration-first mod: no machines, no progression, just surfaces. Every texture is generated from code, so the whole set shares one lighting model — metal reads as metal, glass reads as glass, and emissive panels actually light up under a PBR shaderpack.

![Structura overview](docs/screenshots/01-overview.png)

## What's inside

| Set | Examples |
| --- | --- |
| **Metals & industrial** | carbon fiber, forged carbon, brushed / polished steel, diamond plate, copper, rusted and galvanized steel, brass mesh, perforated sheet, anodized panel, rivet panels, grating, gold foil |
| **Stone & concrete** | polished concrete, granite, basalt, marble, asphalt, industrial brick, lab tile, cleanroom surfaces |
| **Glass (10 types)** | clear, frosted, blueprint, smoked, solar, reactor, dichroic, diagonal-frame, cyber-neon, frosted-neon |
| **Sci-fi / mech** | mech armour (plate, segmented, camo, greeble, hydraulic, vent core), 9 black honeycomb hard-surface panels, cyber circuits, neon walls, sci-fi panelling |
| **Laboratory** | cleanroom walls and floors, biohazard markings, cabinets, lab wall panels |
| **Lighting** | light panels, light boxes, trim strips, neon accents — all driven by the `_s` emissive channel |
| **Pipes & cables** | 6 solid conduits + 6 pulsed energy conduits, auto-connecting across all six neighbours (CTM) |
| **Markings & decals** | warning stripes, hazard plates, arrow / hazard / number / zone decals, trim and crown mouldings |
| **Weathering** | rust, oil, dust, moss, water, cracks and graffiti overlays, each in 5 intensity levels |
| **Decorative faces** | hemp panel faces in raised / recessed / mixed variants, five silhouettes (square, bold, bold-inverted, rounded, rounded-inverted), four rotations each, plain and polished |
| **Configurable panels** | two-material custom panels — pour any two blocks into the GUI, flag each half as emissive, one block covers the whole set |
| **Automation** | pattern fabricator (target block is never consumed, top-in / bottom-out for hoppers and GT pipes), AE2 pattern provider that turns a 3×9 panel grid into crafting patterns |
| **Tools** | light wand, marking wand, copy wand, wrench, and a node post with in-world cable routing |

## Requirements

| | |
| --- | --- |
| Minecraft | 1.7.10 |
| Forge | 10.13.4.1614 or newer |
| Java | 8 (client) |
| Shaders (optional) | [Angelica](https://github.com/GTNewHorizons/Angelica) 2.2.x + a **labPBR** shaderpack |

Install the jar into `mods/` on **both client and server**. No resource pack is required — all textures ship inside the mod.

### PBR and emissive lighting

Every block surface has an albedo texture plus, where it matters, a matching normal map (`_n`) and a specular/emissive map (`_s`). Those maps are plain labPBR: the alpha channel of `_s` is emission (`254` = full glow, `255` = none).

That means:

- **With a labPBR shaderpack** (tested with BSL and Complementary "Neon" builds under Angelica 2.2.43) you get normal-mapped metal, roughness variation and glowing light panels.
- **Without shaders** you still get the full 64× texture set, but **nothing glows** — vanilla rendering has no emissive pass.
- OptiFine is **not** a supported path on 1.7.10; the `_s` semantics differ.

## Screenshots

| | |
| --- | --- |
| ![PBR close-up](docs/screenshots/02-pbr-closeup.png) | ![Glass at night](docs/screenshots/03-glass-night.png) |
| Normal-mapped metal and honeycomb panels | The glass range, lit from behind |
| ![Pipe network](docs/screenshots/04-pipes.png) | ![Lab scene](docs/screenshots/05-lab-scene.png) |
| Six-way auto-connecting conduits | Cleanroom / laboratory set |

## Building from source

Requires **JDK 17 or newer**.

```bash
./gradlew build
# -> build/libs/structura-0.76.11.jar
```

`./gradlew runClient` starts a development client with Angelica, NEI and CodeChickenCore already on the classpath, so shaders can be tested without assembling a pack.

> First sync pulls the GTNH toolchain. From mainland China this can be slow; add a Maven mirror in `settings.gradle.kts` if needed.

## Compatibility and limitations

- Developed and tested on **GTNH 2.8.x / 2.9.x**; it also runs on a plain Forge 1.7.10 client, just without PBR.
- ArchitectureCraft is optional: if it is installed, its blocks are filtered out of the frame item. No other mod is required.
- AE2 is optional: the pattern provider registers itself only when Applied Energistics 2 is present. It needs one channel on the ME network it is attached to.
- CTM applies to Structura's own blocks (pipes, cables, panels, borders).
- Weathering overlays and the node post are block-entity backed; very large numbers of them will cost tick time, same as any tile-heavy decoration mod.
- Client and server versions must match — the mod uses its own network channel for overlays.

## License

MIT — see [LICENSE](LICENSE). Textures are generated procedurally and are covered by the same license.

---

## 中文说明

**Structura** 是一套面向 Minecraft 1.7.10 的高清建材模组：115 个方块 ID、287 个变体，贴图全部由代码程序化生成（64×，部分 512×），自带 labPBR 法线（`_n`）与高光/自发光（`_s`）。

- **光影**：需要 Angelica 2.2.x + 支持 labPBR 的光影包（BSL / Complementary 的 Neon 移植版）。不装光影时只有高清贴图，**自发光不亮**。
- **安装**：jar 放进 `mods/`，客户端与服务端都要装；不需要额外资源包。
- **内容**：金属/石材/混凝土、10 种玻璃、机甲与赛博朋克面板、实验室洁净间、发光灯板、警戒线与地面标识、12 种六向自动拼接的管路/线缆、8 类污渍与涂鸦（各 5 档浓度）、三支法杖与节点桩。
- **构建**：JDK 17+，执行 `./gradlew build`，产物在 `build/libs/`。

问题与建议请开 [Issues](https://github.com/ImgoodWK/Structura/issues)。
