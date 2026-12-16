# Structura Manual · 0.93.0-dev

[简体中文](zh_CN.md) · This guide covers the development build. Older versions may differ. The interactive block gallery is available in the game.

- **Getting Started**　[Structura Manual · 0.93.0-dev](#page-what) · [Three minutes in](#page-start) · [Carving shortcuts](#page-shortcuts) · [Search & save](#page-navigation)
- **Materials**　[Blanks and Chisel](#page-base) · [Recipes](#page-recipes)
- **Tools**　[The Dye Table](#page-dyetable) · [Edge Light Wand](#page-wand_light) · [Marking Wand](#page-wand_mark) · [Copy Wand](#page-wand_copy) · [Carving Tool](#page-carve_tool) · [Building Wrench](#page-wrench)
- **Decoration**　[Decoration](#page-overview) · [Edges and Connectivity](#page-rules) · [Spreading](#page-spread)
- **Block Gallery**　[Block Gallery](#page-blocks)
- **Carving**　[Carving or building](#page-concept) · [Carving and lettering](#page-usage) · [Workshop · Wayfinding wall](#page-workshop) · [Design a component](#page-works) · [Labels, decals and status](#page-signs) · [Blueprints and themes](#page-blueprint) · [Weathering and trim](#page-surface)
- **Custom Panels**　[Custom Panels](#page-custom) · [Fabricator and Automation](#page-fabricator)
- **Node Posts**　[Node Posts](#page-node) · [Node Panel](#page-node_gui)
- **Compatibility**　[Troubleshooting](#page-troubleshooting) · [Compatibility and Trade-offs](#page-limits)

## Getting Started

<a id="page-what"></a>

### Structura Manual · 0.93.0-dev

#### Pick a project

- Build a wall. Start with materials and recipes. Use the Edge Light Wand to tint a block, add edges and spread the finish across matching blocks.

- Cut an inset or label a panel. Right-click air with the Carving Tool and select Shapes or Text. Each face stores its own design.

- Add a truss, armor or parking bay. Hold the Carving Tool and press Left Alt+W. Leave space in front of the surface for the build.

- Make an indicator. Search for “status” and test redstone before choosing a machine signal.

- Mark a route. Link Node Posts in the same group to trace paths or separate equipment bays.

> Ctrl+F searches, Ctrl+B bookmarks a page and H opens navigation help.

<a id="page-start"></a>

### Three minutes in

#### 1 Build a test wall

Put sand in all four corners, gravel at the middle of each edge and a clay ball in the center. You get 16 Construction Blanks. Use Chisel to choose a material and build a 3×3 wall with room in front.

#### 2 Finish one block

Right-click the center with the Edge Light Wand. Choose a color and edge, then close the Dye Table. Sneak and right-click air to set the range. Sneak and right-click the finished block to spread. If it has a wear mark, only the mark spreads.

#### 3 Label the wall

Right-click air with the Carving Tool, select Text and type 7. Close the panel and right-click the wall. In Text mode, sneak and right-click that face to erase the letter.

#### 4 Add a brace

With the tool in hand and menus closed, press Left Alt+W. Choose Truss B, set width to 1 and height to 3, then choose Save & use. Right-click the top left of the wall. The brace runs down from there.

> Press Left Alt+W and choose Carve to return to lettering. If a shortcut does nothing, close menus and check the held tool.

<a id="page-shortcuts"></a>

### Carving shortcuts

Close menus and hold the Carving Tool. Hold Left Alt for the single keys below. Add Left Shift to cycle settings backwards.

#### Builds and areas

- W opens Design. P samples a carved face, L toggles the sampling lock, B edits an area and X cancels the selection.

- U scans a blueprint, I places it and T replaces a theme. Left Shift+T starts an admin color swap. Check the scope before confirming.

- Comma cycles weathering brushes. Apply with O. Period cycles trims. Apply with N.

#### Shapes, lettering and signals

- G changes profile, R rotation, M mirror, D depth, K rim and H glow.

- F changes font, J margin, A alignment, V layout, C custom color and S signal source.

#### Save and restore

- Left Alt+Left Shift+arrow saves a preset. Left Alt+arrow recalls one. Up, Right, Down and Left map to slots 1 through 4.

- Ctrl+Z undoes regular edits. Ctrl+Y redoes them. Undo components in Design.

> H alone in the book opens navigation help. Left Alt+H in the world adjusts glow.

<a id="page-navigation"></a>

### Search & save

#### Find a passage

Click the header or press Ctrl+F. Type or paste with Ctrl+V. The counter shows matching pages. Enter advances and Shift+Enter goes back. Esc leaves the field. Press Esc again to close.

- Click a chapter to expand it, then a title to read. Scroll over the index or the page. Left and Right turn pages. Home and End jump to the top and bottom.

- Gallery searches include display names, short registry names and descriptions. Try a shorter term if nothing matches.

#### Return to a page

- Ctrl+B or the brackets below toggle a bookmark. A star marks a saved page. B cycles through bookmarks in book order.

- R cycles through the last 8 distinct pages. Backspace retraces up to 32 visits. H opens this guide.

> Closing the book saves your page, recent list, bookmarks and history locally across worlds and languages. Search terms stay out of the file.

## Materials

<a id="page-base"></a>

### Blanks and Chisel

#### Standard materials

Open Chisel's selection screen and insert a Construction Blank. Pick a metal, stone or panel. Check one sample against the gallery before cutting a batch.

#### Hemp faces

Combine white hempcrete and a Construction Blank in any order for two Hempcrete Blanks. Insert a Hempcrete Blank into Chisel to select a decorative face. Standard hempcrete belongs to a separate group.

#### Missing choices

Check the input blank. Custom Panels have a separate recipe and chapter.

> If Chisel is missing or registration fails, Structura registers one-for-one fallback recipes for standard materials. Several outputs share the same input, so a crafting table may show only one. The hemp route still needs white hempcrete.

<a id="page-recipes"></a>

### Recipes

#### Construction Blank ×16

- Top and bottom rows each take sand, gravel, sand.

- The middle row takes gravel, a clay ball, gravel.

#### Structura Manual

Put glass in the center and a Construction Blank on each of its four sides. Leave the corners empty.

#### Shapeless recipes

- One Construction Blank and one white hempcrete make two Hempcrete Blanks.

- One Construction Blank and one glass make four Custom Panels.

#### Panel Fabricator

- Top and bottom rows each take an iron ingot, redstone, an iron ingot.

- The middle row takes a piston, a Construction Blank and a piston.

#### Node Posts

Place glowstone dust in the center, redstone directly below and iron ingots in all seven remaining slots. A batch gives 64 posts with the same group ID. Combine a post with two iron ingots for eight.

> Check NEI if your modpack changes a recipe.

## Tools

<a id="page-dyetable"></a>

### The Dye Table

Right-click any decorated host with the Edge Light Wand. Sections run top to bottom: colour, edge, line, motion, wear, marking, exact colour, breathing. Everything applies instantly; there is no OK button.

#### Tint mode

- Glow tint: the body keeps its texture, only the edge is tinted and glows. Most common.

- Full tint: body and edge together, for recolouring a material.

> Strength zero is not "no colour". Once a colour is set the edge keeps a 45% brightness floor and 18% opacity. To remove an edge, switch style to None.

#### Seven edge styles

None / Solid / Dashed / Double / Inset / Corner / Hazard.

The first five derive their colour from the material's own shading: white walls get white edges, dark steel gets dark ones. Hazard is printed tape, and you supply both colours.

#### Line

- Position: outer (default, joins with neighbours), centre, inner.

- Width: standard / thin / thick / plate. Each width is a separate texture set, not a scale.

- A and B swatches: click one to edit it. B only matters for hazard, so clicking B switches style to hazard.

- Opacity: 100 / 62 / 37 / 19, hazard only.

#### Motion

Still / Flow / Breathe / Sweep, speed 1 to 4. Under hazard this row becomes stripe animation.

Redstone: signal drives brightness; Inverse: signal turns it off.

#### Wear

None, rust, oil, dust, moss, water, cracks, graffiti, glow graffiti. The slider next to it sets strength 0 to 5.

#### Marking

The bottom row is the Marking Wand's four modes: off / CTM / single / manual, using colour A.

#### Exact colour

The input box takes 255,128,0 or #FF8000, applied to the selected swatch.

#### Favorite colors

Copy and paste color values. Six recent and six saved colors persist locally. Click the top tabs to switch on narrow screens. Both panels appear together on wide screens.

<a id="page-wand_light"></a>

### Edge Light Wand

The entry point to the whole decoration system. It changes nothing by itself.

- Right-click a block: open the Dye Table.

- Sneak right-click a block: spread.

- Sneak right-click air: cycle spread range, 3x3 to whole patch.

> No durability, no charging.

> Clear moved into the Dye Table. The sneak right-click slot went to spreading, which you do far more often.

<a id="page-wand_mark"></a>

### Marking Wand

Not the same as the Dye Table edge: that one styles the edge layer, this one paints a separate line on the surface. You can draw three sides, or only the outer contour of a whole wall.

- Right-click a block: add an outline in the current mode.

- Sneak right-click: clear this block's outline.

- Right-click air: cycle presets (white standard / thin / thick, hazard yellow, red, black).

- Sneak right-click air: cycle modes, CTM, single, manual, off.

#### Modes

- CTM: connected outlines only draw the outer contour.

- Single: every block draws its own full ring, good for grids and tile seams.

- Manual: four edges toggled individually, top face only, read as north-up.

> The line uses colour A. It is paint, it does not need a second colour state.

> No durability; the wand remembers its mode.

<a id="page-wand_copy"></a>

### Copy Wand

Copies the whole decoration: colour, edge, strength, motion, redstone, wear, position, marking.

- Right-click: copy this block; in plane or cube mode this is corner one.

- Sneak right-click: paste.

- Right-click air: cycle range, single / diagonal plane / diagonal cube.

- Sneak right-click air: cancel an unpaired corner.

> [!IMPORTANT]
> At most 8192 blocks, 40 block reach. Over that the chat says the range is too big instead of silently doing half.

Blocks without a decoration host are skipped and counted, so brushing over glass or machines is safe.

> Copies configuration, not blocks.

<a id="page-carve_tool"></a>

### Carving Tool

#### Two ways to right-click

- Regular carving. Right-click air, choose Shapes or Text, then right-click a face to apply. Sneak and right-click to remove just the selected layer.

- Building. Press Left Alt+W and choose Save & use. Right-click places a group. Sneak and right-click an existing component to copy it. Select Carve in the design screen to return to regular carving.

#### Four material slots

Right-click air, put a material in a slot and right-click that slot to select the fill. In survival a new regular fill costs one item. Reusing the same fill and lettering are free. Components charge per slot used across the group.

> The tool stores settings and supplies. Each block face stores its own carving.

> Search the manual for “shortcuts” to see the key list.

<a id="page-wrench"></a>

### Building Wrench

One job: right-click a rotatable block to turn it to the next facing. Hemp faces and shape ramps accept it.

- Registered under craftingToolWrench, so GT wrenches work too.

- Only blocks with declared valid facings respond. No reaction is normal otherwise.

> No durability.

## Decoration

<a id="page-overview"></a>

### Decoration

#### One block or one face

Open the Dye Table with the Edge Light Wand to set color, edges, animation, wear and markings. The Carving Tool adds shapes and lettering to individual faces. Try a common finish across a wall, then label each bay.

#### Test a sample

Right-click a building block with the Edge Light Wand. If the Dye Table opens, the block supports decoration. A similar-looking block from another mod may lack decoration data.

- Check the range before spreading. A source with a wear mark spreads only the mark.

- Switch to the Carving Tool and right-click air to choose Text. If the tool still places components, press Left Alt+W and choose Carve.

> [!IMPORTANT]
> Decorations live on the tile entity. Copy designs before dismantling. A dropped item may lose the finish.

<a id="page-rules"></a>

### Edges and Connectivity

#### Only the contour

Edges are decided per screen edge: if the neighbour across that edge carries the same decoration, the edge is skipped. A finished wall therefore has lines only around the outside.

#### Corner style

Corner draws only the four corners, so a whole patch is left with marks at the contour turns, like angle brackets.

#### Inner

Inner is not an inverted mask. It asks per edge: the neighbour is empty AND that empty block has lines on all four sides. Regions larger than one block are not guessed at.

#### Boundaries

- Clear removes tint, edge, strength, motion, redstone, wear and line position, but not markings or carving.

- Scrolling the hotbar closes the panel; that is the server validating interaction every tick.

- Breaking the block drops the decoration with it.

<a id="page-spread"></a>

### Spreading

Sneak right-click air cycles five ranges: 3x3, 5x5, 7x7, 9x9, whole patch. Default 5x5.

Sneak right-click a block pushes its decoration out. What travels depends on wear:

- With wear: only the wear spreads, strongest at the centre and thinning outward.

- Without wear: the whole decoration fills the connected same blocks.

> Range is client-side only and resets to 5x5 after restarting. The item tooltip always shows the current tier.

## Block Gallery

<a id="page-blocks"></a>

### Block Gallery

In registration order: metals, stone, glass, industrial, mech, cyberpunk, lab, animated, honeycomb, shapes, conduits, framed plates, seamless panels, trims, blends, seam panels, hemp, functional.

Hover an icon for its name and a one-line note.

## Carving

<a id="page-concept"></a>

### Carving or building

#### Carve an existing face

A regular carving affects the selected face. The rim keeps the original surface, a sloped transition leads inward and your chosen material fills the center. Try a light shell with a dark center and compare recessed and raised profiles.

> Try the same outline with a different fill.

> Depth on full blocks relies mainly on shading. Choose regular carving to keep a passage clear.

#### Add a truss

Hold the Carving Tool and press Left Alt+W to open Design. Multi-block pieces need extra space. Use them for open trusses, armor or floor markings. Components and regular carvings have separate undo controls.

<a id="page-usage"></a>

### Carving and lettering

Right-click air to open the pen. Switching tabs changes what the pen does in the world.

#### Shapes

Choose the outline, transition, radius, mask, separation, relief and glow. Right-click one of the four slots to select its material. Right-click a face to carve. Sneak and right-click to clear that face's shape.

#### Text

Type or paste text. Use the same linked glyph across a filled rectangle to make a large letter. Use up to 64 blocks in total, including 1×64 strips. A gap or extra cell can break the rectangle. Sneak and right-click in Text mode to remove lettering.

#### Materials

Reach is 8 blocks. In survival, assigning a new fill consumes one block. Reusing the same fill or applying text costs nothing. With an empty slot, the pen keeps the old fill or uses the surface.

<a id="page-workshop"></a>

### Workshop · Wayfinding wall

#### Try one block

Build a 4×3 concrete wall. Put carbon fiber in your pen and right-click its slot. Choose a rounded shape. Aim at the wall to preview the fill, face and stock on the left. Right-click once.

#### Fill the rectangle

Left Alt+P samples a design. Left Alt+L locks shape settings while sampling. Use Left Alt+B on opposite corners, check the cost and repeat on the second corner to commit. Left Alt+X cancels. Stay within 8 blocks of every cell. Limit 64 cells and 60 seconds.

> [!IMPORTANT]
> Ctrl+Z undoes and Ctrl+Y redoes up to 16 steps. Materials are not refunded. Changes by other players block restoration.

#### Add a label

Enter A-01 in Text, select queue and disable linking. Apply across four blocks from left to right. Left Alt+Left Shift+arrow saves settings. Left Alt+arrow recalls. Each arrow stores one preset including the slot number, never items.

#### Refine the cut

Hold Left Alt and use G for profile, R for rotation, M for mirror, D for depth, K for rim and H for light. Add Left Shift to cycle backwards. Special profiles work per cell. Rims cost no extra material. Physical depth affects geometric relief only.

> Press H in the book for navigation and bookmarks.

<a id="page-works"></a>

### Design a component

#### Build a 2×6 truss

Hold the Carving Tool, close menus and press Left Alt+W. Choose Truss. A Riveted shows joints, B Braced has integral crossbars and C Open keeps just the side beams and diagonals.

- In Size, set Width to 2, Height to 6 and Sections to 3. One grid square is one block. Width ranges from 1 to 8 and height from 1 to 16. The area limit is 64 blocks.

- Click Widths linked to adjust each side separately. Try 6/32 for the left beam, 4/32 for the right and 3/32 for the brace. Set the crossbar separately. Linking again copies the left width to the right.

#### Fill one triangle

- In Finish, select materials for Beams, Brace and Crossbar. For a uniform finish, select a beam or brace and click Match all beams.

- Set All fills to Air. Click one triangle in the preview and give it a dark gray finish. The other triangles stay open.

- On one triangle, Reset fill restores its shared finish. On All fills, Reset fill clears every individual triangle override.

#### Armor and yard markings

Use Armor for a column base. Choose a frame, panel, fittings and seams. Use Yard for parking bays or hazard stripes. Set the main line, secondary line, light strip and background separately.

> In Shape, Solid centers the piece, Relief sits close to its support and Normal map suits painted lines. The preview shows the front regions only.

#### Place, copy and refund

- Choose Save & use. Right-click the top left of the wall. On floors, north is up, so start at the northwest corner. Armor and yard designs need backing under every occupied cell. Leave a layer of air in front for all modes.

- In build mode, sneak and right-click a placed component to copy its design. Custom materials come from the current tool slots. Survival charges one item per distinct slot used per build, even when a slot serves many parts. Creative placement is free.

- Press Left Alt+W and choose Undo build. Use the same tool in the same session and dimension, within 8 blocks of the starting point. Only the last intact group qualifies. Leave each original slot empty or with room for more of the same item.

> [!IMPORTANT]
> Choose Carve under Left Alt+W to resume lettering or carving. Use Ctrl+Z for regular edits and Undo build for components.

<a id="page-signs"></a>

### Labels, decals and status

#### Number a rack

In Text, enter RACK-##. Use Left Alt+V for horizontal layout. With Left Alt+B select seven columns and three rows from the top left, then confirm. Each row gets a number. For two different lines try A|B. Queue mode treats the separator literally.

- Left Alt with F, J or A changes dot style, margin or alignment. C toggles custom color. In Text, Ctrl+Shift+V pastes #RRGGBB or R,G,B. Ctrl+Shift+C copies.

#### Make a monochrome decal

Open the decal editor in advanced text settings. Choose 16 or 32 dots before drawing an arrow. Undo a stroke, save the stamp and try it on one block.

#### A one-block status display

Place a carvable block directly in front of the device and write on the outward face. If the lettering faces south, the device belongs one block north of the sign block. Leave no gap or cable between them.

- Hold the tool and use Left Alt+S to select a source, then rewrite the character. GT active reads machine activity, AE2 online reads node activity and OC running reads the host.

- Test Level 0-F with a lever powering the sign block. F means 15. Redstone uses incoming power at the block. Device modes sample only the block directly behind the written face.

> Aim the tool at the face to check the reading. Active gives 15, inactive gives 0 and a question mark means no reading. Choose Fixed and write again to stop tracking.

<a id="page-blueprint"></a>

### Blueprints and themes

#### Duplicate a wall section

- With the pen, use Left Alt+U on opposite corners of one plane, up to 64 cells. The size message confirms your session blueprint. Scanning again replaces it.

- Rotate with Left Alt+R or mirror with Left Alt+M. Aim at the target origin and press Left Alt+I. Check costs and repeat there to confirm. Left Alt+X cancels the selection.

> [!IMPORTANT]
> A scan takes one face plus whole-block decoration. Blank cells can clear old designs and text. In survival, stock the four pen slots with matching fill materials and variants.

#### Change the palette

Select a new fill. Enable custom tint to recolor. Use Left Alt+T on both corners and repeat to confirm. Test a small patch first. Check existing carved fills, text and whole-block colors. The underlying building blocks stay in place.

#### Presets and colors

Open Detail then Presets. Lock shape, slot, ink and text separately while sampling or recalling. Slots 1 to 4 map to up, right, down and left. Left click to load. Right click to save. Repeat within four seconds to overwrite a slot.

#### Replace matching colors

Click a target color. Aim at the original and use Left Alt+Left Shift+T. Fixed lettering takes priority over marking and body tint. Check the count and colors. Repeat at the same position within ten seconds. Ctrl+Z undoes the change.

> [!IMPORTANT]
> Creative operators only. Up to 512 editable cells in loaded chunks of this dimension. Status colors, lighting switches and base blocks stay intact. Manual edges and decals follow blueprint rotations and reflections. Letters stay upright.

<a id="page-surface"></a>

### Weathering and trim

#### Build an old factory wall

Leave a window opening in old factory panels. Add a steel frame and brace, then rotate with the wrench. Heavy industry, cleanroom, server room, modern and old factory each offer eight panels. Observation and glass panels are solid decorations.

- Hold the pen and use Left Alt+comma to select environmental aging. Use Left Alt+O on opposite corners. Check the preview and repeat at the second corner. Try edge wear, layered marks or weld repairs.

- Left Alt+period selects smart trim. Use Left Alt+N on both corners and confirm as above. Check doorways, glass and open edges. You can also choose a baseboard or light channel.

> [!IMPORTANT]
> Trim checks the chosen face but writes whole-block markings. Erasing also affects the block. Try one cell first. Left Alt+X cancels a selection.

## Custom Panels

<a id="page-custom"></a>

### Custom Panels

An empty panel whose look you fill in: two materials, which face, and orientation, all chosen in the panel.

Cheap on purpose: one blank plus one glass gives four. You will iterate on colours, so expensive materials would stop you trying.

#### Why a chisel will not touch it

It needs a tile entity to store its look, and Chisel skips blocks with tile entities to avoid wiping container data.

#### Where it fits

The diagonal split is itself the decoration: one half bright, one half dark. Good for machine shells and floor zoning.

> Pairing two mirrored panels gives diamonds and chevrons.

<a id="page-fabricator"></a>

### Fabricator and Automation

#### Four slots

Slot 0 is the target and is never consumed; slots 1 and 2 are inputs; slot 3 is output. Put a sample panel in slot 0, two materials in 1 and 2, and the output copies the sample.

#### Why the target survives

It is a template. Consuming it would consume the reference.

#### AE pattern provider

With AE2 installed the fabricator also acts as a pattern provider, and pattern changes notify the network. Without AE2 it simply does not exist.

> Output matching compares item and NBT, not stack size, so a stack of two never deadlocks the slot.

## Node Posts

<a id="page-node"></a>

### Node Posts

A post that occupies one block and holds a line. Posts in the same group connect automatically: corridor guidance, pipe routes, zone borders, equipment labels. It carries nothing; it is purely visual.

#### The post

Base and cap use the dark structural colour. The four corner posts use the light node colour. The core is cyan. The cross-section of the base, posts, core, lamp ring and cap never changes.

#### Shaft height

The bottom of the Route page has Shaft: short, default, tall. The whole group changes together. Only the shaft between the cone and the lamp ring grows or shrinks, and the waist band stays in the middle of that span. Base, cap and lamp ring keep their size, and the width does not change. Default matches the post from before this setting existed.

Height trim is separate. It moves the line in steps of 1/32 block, not the post.

#### Placing

- Right-click to place. It binds a group id, or joins the stack in your hand.

- Empty-hand right-click opens the group panel; empty-hand sneak right-click removes it, and the drop keeps the group.

#### Group limits

64 per craft, one stack. Refill: one post plus two iron gives eight.

- At most 64 posts per group.

- Maximum link distance between adjacent posts is 24 blocks.

#### The ring is a status light

When the group is valid, the ring and the core are cyan. They turn red when the group has a problem: too far, illegal height, broken numbering, or full. A custom ring colour on the Colour page stops following that status. Turning Node light off draws the ring and the core as grey parts.

> [!IMPORTANT]
> A post does not light nearby blocks. Always lit only keeps the line and the text from following world brightness.

<a id="page-node_gui"></a>

### Node Panel

Empty-hand right-click a post. The top row shows sequence, valid count and baseline; it comes from the server because one post cannot see the whole group.

#### Page 1 Route

Height mode (fixed / free), routing (straight / right-angle / sag), line style (stripe, dual, dashed, double rail, light band, arrow, none), position (top / middle / bottom), height trim (1/32 block steps, plus or minus 0.5; this moves the line), line width, brightness, opacity, loop, numbering.

Three toggles: always lit, hide model, node light.

Shaft height has three steps: short, default, tall. Only the shaft length changes. Base, cap, lamp ring and every cross-section stay the same width.

#### Page 2 Colour

Five targets: A, B, node, ring, text. Pick a target, then an eight-colour palette or the RGB box. Auto on the ring is cyan when valid and red when the group has a problem.

#### Page 3 Decoration

Single or double line with four spacings, text plate, scroll direction, speed, eight font sizes, separator.

#### Footer

Split into new group, renumber, done. Renumber fixes broken sequences after removing a post from the middle.

On Colors, Ctrl+C copies the current color and Ctrl+V pastes RGB or HEX. Select Ring and Auto to restore status colors.

> [!IMPORTANT]
> Check the footer for faults. Click Split group or Reorder twice within four seconds to confirm.

#### Reuse a style

Select Fade on Lines and set A and B on Colors. On Signs, Pulse adds a moving highlight. Speeds range from 1 to 4.

Copy a style, open another group and choose Apply style. Labels and colors are included. The target keeps its loop and height mode. Choose Power, Logistics, Cooling or Walkway for a preset. Undo the last style application before closing the panel.

#### Manage branches

Name the group. Check the straight-line anchor total and first fault. At the start node, pin the segment to keep its current style and A/B colors. Select group inheritance to follow the group again.

- Choose an in-range node in this group without a direct connection and connect. Each start allows one extra branch. Unlink removes it.

- Enable redstone control and power the start node. Cutting power hides its outgoing lines while leaving posts and other nodes in place.

## Compatibility

<a id="page-troubleshooting"></a>

### Troubleshooting

#### Save is disabled

Check area and materials. An 8×8 plan fits the 64-block limit. An 8×9 plan exceeds it. If a truss is too crowded, reduce Sections, then narrow the side beams or brace. Give at least one visible region a material.

#### Nothing appears

Move within 8 blocks of the anchor. Check build permission, move entities aside and clear the layer in front, including grass and snow. Armor and yard markings need backing. Check that the selected tool slots contain usable blocks.

#### Wrong direction or finish

Start at the top left on walls and the northwest corner on floors. A quarter turn swaps width and height. Copied designs refer to slot numbers. Check the current blocks and variants in those slots.

#### Refund failed

Return to the starting point in the original dimension. Empty the original slots or leave space in matching stacks. Disconnecting, changing tools, breaking a cell or editing the group can prevent undo.

#### No status reading

Aim the tool at the text. A question mark means no valid reading. Zero means a valid off state. Test the face with a redstone level first. Check the source and the device directly behind the block, then rewrite the text after changing sources.

<a id="page-limits"></a>

### Compatibility and Trade-offs

#### Chisel

Hempcrete stays in Chisel's group; we add a blank as a stepping stone. Blocks with tile entities cannot be chiselled.

#### Components and external blocks

Design includes trusses, armor and yard markings. Keep the relevant mods installed if you use their materials. The Beiling example world also contains native Chisel and ArchitectureCraft blocks.

#### Device status

GT, AE2 and OC readings require a device with the corresponding interface. Tests with real GT and OC devices are pending.

#### Wrench

Registered under craftingToolWrench, so GT wrenches work. Only blocks with declared facings respond.

#### AE2

Loaded through reflection. Without AE2 nothing changes; with it you gain the pattern provider.

#### Shaders

Textures ship labPBR _s and _n. Some shader packs ignore normals at default settings, so treat albedo as the source of truth for relief.

#### Known trade-offs

- Opaque full blocks allow about 0.012 blocks of relief, so carving depth is shading.

- Edge widths are four texture sets, not a continuous scale.

- Animation frame index is global, so a light cannot chase around a ring.

- Decoration lives in the tile entity and dies with the block.
