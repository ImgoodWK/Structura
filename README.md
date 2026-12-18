# Structura

**0.76.11-anchor-dev** · [AI 定位与实时施工](tools/anchor/README.md) · [AI Anchor guide](src/main/resources/assets/structura/manual/en_US/agent_anchor.txt) · [Local client](tools/anchor/agent.py)

This branch brings the AI Anchor from 0.94.0-dev to the 0.76.11 public source. It has fewer blocks than the full development build. Keep worlds created with newer content on their matching mod version.

The [中文手册](docs/manual/0.93.0-dev/zh_CN.md) and [English manual](docs/manual/0.93.0-dev/en_US.md) cover the separate 0.93.0-dev build. [Earlier manual resources](https://github.com/ImgoodWK/Structura/tree/ec78efc084c4bd14726b62f4ff659c0ef6fa3a0b/src/main/resources/assets/structura/manual) remain available.

## 雕刻笔上手 · Carving Tool in 0.94.0-dev

以下操作适用于完整开发版 **0.94.0-dev**。公开主线 0.76.11-anchor-dev 没有这套面板。

1. 手持雕刻笔，**右键空气**打开面板。鼠标停在左侧按钮上查看用途。**潜行（默认 Shift）+ 右键空气**可直达构件设计。
2. 试做斜撑时选「斜撑 → B 一体横档」，宽 1 格、高 3 格。到「几何」选实体、浮雕或平面法线。想透空就把「选材 → 全部填面」设为「留空」。
3. 墙前留一层空气，点「保存并启用」，右键墙面左上格。潜行右键已放构件可吸取设计。回设计台点「撤销施工」可撤销最近一组。
4. 右键空气选「普通雕刻」即可刻图或写字。此时潜行右键方块会清除当前层。在选区模式下，同一动作会取消选区。

[雕刻笔操作](src/main/resources/assets/structura/manual/zh_CN/shortcuts.txt) · [构件设计台](src/main/resources/assets/structura/manual/zh_CN/works.txt)

**Full 0.94.0-dev build only.** Right-click air with the tool and hover over an action for help. Sneak and right-click air to open Design. Choose Truss B, set the size to 1 × 3 and pick Solid, Relief or Normal map under Shape. Leave a layer of air in front of the wall. Choose Save & use and right-click the top-left block. Sneak-use a component to copy it. Use Undo build in Design or choose Carve to resume single-face edits.

[Carving controls](src/main/resources/assets/structura/manual/en_US/shortcuts.txt) · [Design guide](src/main/resources/assets/structura/manual/en_US/works.txt)

## AI Anchor

Craft two anchors with two Construction Blanks, a compass and redstone dust. In single-player, right-click one empty-handed to set A. Sneak-right-click another for the opposite corner B. Sneak-right-click A to disconnect. Anyone with local write access to the save's `structura-agent` directory can submit plans while connected. Keep the game unpaused.

Run the [Python client](tools/anchor/agent.py) from a trusted local assistant. Replace WORLD with the save folder. Use `status`, then `inspect`, then `preview` before building. The [beam](tools/anchor/beam.json) and [pavilion](tools/anchor/pavilion.json) examples require ArchitectureCraft and Chisel. Survival uses finished inventory items. Undo is limited to the current selection. Offline checks cover the protocol and plans. In-game verification is pending.

```sh
python tools/anchor/agent.py WORLD status
python tools/anchor/agent.py WORLD inspect
python tools/anchor/agent.py WORLD preview tools/anchor/beam.json
```

## Building materials

**HD building materials for Minecraft 1.7.10 with procedurally generated 64× textures, labPBR normals, emissive lighting, self-connecting pipes and configurable decorative panels.**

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
# -> build/libs/structura-0.76.11-anchor-dev.jar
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

**Structura** 是一套面向 Minecraft 1.7.10 的高清建材模组。公开源码在 0.76.11 上增加了 0.94.0-dev 的 [AI 定位方块和本机实时施工接口](tools/anchor/README.md)。较新开发版存档请继续使用对应版本，避免方块缺失。

- **光影**：需要 Angelica 2.2.x + 支持 labPBR 的光影包（BSL / Complementary 的 Neon 移植版）。不装光影时只有高清贴图，**自发光不亮**。
- **安装**：jar 放进 `mods/`，客户端与服务端都要装；不需要额外资源包。
- **内容**：金属/石材/混凝土、10 种玻璃、机甲与赛博朋克面板、实验室洁净间、发光灯板、警戒线与地面标识、12 种六向自动拼接的管路/线缆、8 类污渍与涂鸦（各 5 档浓度）、三支法杖与节点桩。
- **构建**：JDK 17+，执行 `./gradlew build`，产物在 `build/libs/`。

问题与建议请开 [Issues](https://github.com/ImgoodWK/Structura/issues)。
