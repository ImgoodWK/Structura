# Changelog

All notable changes to Structura are documented here.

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
