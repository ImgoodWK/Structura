# Changelog

All notable changes to Structura are documented here.

## 0.76.11-anchor-dev

- Added an AI Anchor to the public 0.76.11 source. Select a point or two opposite corners in a running single-player world.
- Added local surveys, a material palette, plan previews, bounded placement and undo. Survival builds consume matching finished items.
- Added optional ArchitectureCraft roof wedges and continuous beams in four directions, with upper and lower orientations.
- Bundled the Python client, protocol guide, and two example plans in `assets/structura/agent/`. See the [usage guide](tools/anchor/README.md) before enabling the interface.
- Offline validation only. The full 0.94.0-dev content set is separate.

## 0.76.11 — decorative faces, configurable panels, optional AE2

120 block IDs (up from 115). Everything from 0.72.29 still works the same; this release adds the
panel family those versions were built for, plus two optional automation blocks.

### Content

- **Hemp decorative faces** — six silhouettes (square, bold, bold-inverted, rounded, rounded-inverted and the plain polished square) in three surface forms (raised, recessed, mixed) and four rotations each, carved from a hempcrete base block. The triangle-panel relief is baked into the albedo so it still reads under a shaderpack; a matching `_s` map makes the polished variants reflect.
- **Chisel progression** — 4 sand + 4 gravel + 1 clay ball → 16 blank blocks; a blank block goes into a chisel and comes back as any of the finished solid building blocks, including the reverse direction. Without Chisel installed the recipe degrades to 1:1 crafting.
- **Configurable custom panel** — one block covers the whole set: pour any two blocks into the GUI (block registry name + metadata), flag each half as emissive, and the panel renders those two materials as a split face. Data lives in the tile entity and syncs through the mod's own channel; halves without a `_glow` icon fall back to vertex brightening instead of a missing texture.
- **Pattern fabricator** — no AE2 required. Slot 0 holds the target panel and is never consumed (pipes cannot reach it), slots 1–2 take the two materials, slot 3 is the output. Top-in / bottom-out / all sides pass-through, so hoppers and GT pipes work directly.
- **AE2 pattern provider** (registered only when Applied Energistics 2 is present) — a 3×9 grid where each panel is one crafting pattern. Attach it to an ME network, the patterns show up as craftable in the terminal, and a craft order is settled on the spot.
- **Wrench** — rotates the directional decorative blocks. GT's own wrench is also accepted.

### Rendering

- Hemp faces use a dedicated `ISimpleBlockRenderingHandler` instead of the vanilla block renderer: per-face tangent frames, one lightmap per block, and a vertex colour computed from the brightest of the block's seven neighbouring light values. A block's own cell is always lit 0 (light propagation stops at a solid block), so reading only the block's own lightmap made every panel render at floor brightness.
- Relief shading is vertical-only on purpose: vanilla mirrors the UVs of the north and east faces, so any horizontal component in the shading gradient flips those two faces and turns a pit into a bump.
- `_s` maps now carry a sane `f0`: the green channel *is* f0 (0–255 → 0–1), not a percentage. Hemp panels ship G=22 (8.6 %) instead of G=140, which was eating half the diffuse term under a shaderpack.

### Fixes

- **Variant blocks always placed as metadata 0.** `Item.getMetadata(int)` returns a constant 0 in 1.7.10 and `ItemBlock` does not override it, while `ItemBlock.onItemUse` uses that value as the placement metadata — so every variant block (hemp faces, diamond plate steps, seamless carbon fibre, and everything else on the shared item block) was written to the world as metadata 0, no matter which variant was in hand. `ItemBlockB` and the blend item block now return the stack damage.
- Emissive light panels no longer use a lightmap that includes block light 15; under a shaderpack that value is read as torch light and multiplied the surface towards warm brown.

## 0.72.29 — first public release

Initial public release of the mod as a standalone 1.7.10 project.

### Content

- 115 block IDs / 287 variants: metals, stone and concrete, industrial panels, 10 glass types, mech armour, cyberpunk and laboratory sets, emissive light panels, trim and mouldings.
- 12 pipe and cable types (6 solid, 6 pulsed) with six-neighbour CTM auto-connection.
- 8 weathering/graffiti overlays (rust, oil, dust, moss, water, cracks, graffiti, fluorescent graffiti), 5 intensity levels each.
- Hazard markings, floor decals, warning stripes, and three wands (light, marking, copy) plus the node post with in-world cable routing.
- labPBR material set: 113 normal maps and 117 specular/emissive maps on block surfaces, generated alongside the albedo textures.

### Rendering

- PBR and emissive output via labPBR `_n` / `_s` maps; tested with BSL and Complementary Neon shaderpacks under Angelica 2.2.43.
- Emissive blocks fall back to plain albedo when no shaderpack is active.
- Full `zh_CN` and `en_US` localisation (287 keys, 1:1).

### Known limitations

- ArchitectureCraft is optional: when installed, its blocks are filtered out of the frame item. No other mod is required.
- OptiFine on 1.7.10 is not a supported rendering path.
