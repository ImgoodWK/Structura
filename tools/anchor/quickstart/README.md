# 从零用本机 Agent 建一座北岭检修库

适用 Structura 0.94.0-dev，协议 1，Minecraft 1.7.10 单人世界。这个案例可用来做首次联调。图纸已经过离线解析和逐格比对，首次实机验收仍待进行。

![从东南侧看入口及机位平面](bay.png)

## 1　第一次准备

1. 选一个能正常启动的独立 GTNH 测试实例。关掉该实例，把 **structura-0.94.0-dev.jar** 放进这个实例的 `mods`，只保留一份 Structura。不要装 `-dev-dev.jar` 或 `-sources.jar`。核对本例还需要的 Chisel 和 ArchitectureCraft（建筑师工艺），已有时无需再加一份。这个案例不会生成 GT 机器，也无需 OC 电脑。
2. 把 **Structura-Agent-Quickstart.zip** 解压到游戏外，例如 `D:\BuildTools\Structura-Agent-Quickstart`。确认这里能看到 `bay.py`、`agent.py` 和 `bay.json`。不用把工具包塞进 mods 或存档。图纸已经生成，直接用即可。运行 design.py 会重写同目录的 bay.json。
3. 使用能在你电脑上读文件、执行命令的 Agent。给它工具目录、指定实例的 saves 路径和目标世界名。发现会话只需读，查询现场和预览也需要向对应世界的 `structura-agent` 目录交投请求。无需访问 region 文件。只有网页聊天权限时，可以自己执行下文的命令，把结果给助手分析。
4. 本机工具使用 Python 3.9+ 标准库，推荐 3.12。打开 PowerShell，执行下列命令。没有 py 启动器时，换成能运行的 python 或实际解释器路径。游戏端无需安装 Python、开发用 JDK 或模型插件。

如果游戏里已经加载了本版 Mod，选中 A 后聊天栏会直接显示连接提示。把这条提示交给本机 Agent，或在工具目录运行 `connect`。它只读当前会话，不创建施工请求。

```powershell
Set-Location -LiteralPath 'D:\BuildTools\Structura-Agent-Quickstart'
py -3 --version
py -3 bay.py plan
```

`plan` 只读图纸，关着游戏也能运行。预期 planned 为 491，roofTiles 为 26。它不会联系游戏。下文命令仅供人工复核或自己动手，Agent 已执行的步骤不用再执行一遍。

## 2　用定位方块告诉 Agent 在哪儿建

在测试实例中新建单人创造超平坦世界，例如 `Structura_QA_Bay`。在创造栏搜索 **AI 定位方块**（`structura:structura_agent_anchor`）。生存配方是两个构筑原坯、一枚指南针和一份红石粉无序合成两个。

1. 面向北方（Z 减小）。在平地**上面**放一块定位方块作为 A，别挖坑把它埋进地里。A 和新铺地板同层。主门朝南，正对 A。图中青色是定位标记，平面图的绿色表示空机位。
2. 正北第 1 到第 12 格为进深，左右各 6 格加中线共 13 格，从 A 同高处往上共 8 格，全范围 1,248 格都要空。检查草、雪层、火把和树叶。地基在下方一层，请选平整实地。工具不会填坑或清障。
3. **空手右键 A 一次**，看聊天提示。只放下不会开启。这个例子不用 B。退到 A 南边两三格，别站在门洞或施工区。保持世界运行，切到桌面时可用 F3+P 关闭失焦暂停，别停在 Esc 菜单。
4. 点选后，Mod 在 `<实例>\saves\<存档文件夹>\structura-agent\` 发布会话。只有本机单人房主可用。只在信任本机程序时开启，能写进该目录的程序可能请求施工。跟 Agent 说的话发在外部助手窗口。

坐标顺序为 X、Y、Z。东为 +X，上为 +Y，南为 +Z。状态里的 A、B、min、max 用世界绝对坐标。图纸和检查范围从 **A** 数起，和玩家头朝哪儿无关。例如 A 在 (100,64,200)，本例范围就是 (94,64,188) 到 (106,71,199)，机位净空是 (98,65,191) 到 (102,69,195)。两个端点都算。

## 3　第一条消息只查现场，先选材

把目录和世界名换成自己的，可把下面这段交给一个从未看过项目的 Agent。

> 请读 D:\BuildTools\Structura-Agent-Quickstart\README.md。只查看 D:\GTNH-Test\saves 下的单人世界 Structura_QA_Bay，主世界。我已空手右键 A。用 bay.py find 找就绪会话，核对存档路径、维度、A、权限和材料表。如果有歧义先停下。我要按 bay.png 做单机位检修库，门朝南，留 5×5×5 净空，不放机器。先报告场地、颜色、玻璃、斜面、光源和推荐方案，已指定的沿用，需要我选的一次列出。只查现场，不施工、不撤销、不改存档文件。

对应的手动步骤如下。find 只列出给定 saves 直属目录中有 level.dat 且会话就绪的候选。核对候选 path 和 world，主世界 dimension 应为 0，A 要和现场相符。不要默认选第一个。修改下例的路径和会话号，后续在同一个 PowerShell 窗口执行。

```powershell
py -3 bay.py find 'D:\GTNH-Test\saves'
$World = 'D:\GTNH-Test\saves\Structura_QA_Bay'
$SessionId = '替换为候选返回的完整 session'
py -3 agent.py "$World" connect --session "$SessionId"
py -3 agent.py "$World" status --session "$SessionId"
py -3 agent.py "$World" palette --session "$SessionId"
py -3 agent.py "$World" inspect --from -6 0 -12 --to 6 7 -1 --session "$SessionId"
```

应看到 ready、canBuild、architectureCraft 为 true，本例没有 B。检查 air=1248、unknown=0、tileEntities=0、risks 为空，还要让生物离开。默认检查只覆盖 A 周围一部分，须显式给全范围。

### 这个案例的推荐用料

| 部位 | 方块与色号 | 成品数 |
| --- | --- | ---: |
| 外壳、柱和顶面 | chisel:hempcrete 白 @0 | 196 |
| 地板、机位、窗下黑框等 | 同种汉麻混凝土，淡灰 @8、灰 @7、黑 @15 | 86、49、36 |
| 机位两侧标线 | 汉麻混凝土黄 @4 | 10 |
| 门上窗带与天窗 | minecraft:stained_glass 蓝 @11 | 28 |
| 两侧窗 | 同种染色玻璃灰 @7 | 48 |
| 两侧斜梁和入口斜楔 | ArchitectureCraft 普通 Roof Tile，白汉麻 @0 基材 | 26 |
| 两端装饰条 | chisel:neonite 橙 @0 | 12 |
| 正式环境灯 | `structura:structura_panel_lightbox@0` | 按实际灯点数量配置 |

**本例的橙色霓虹石只是装饰。** 当前实时白名单开放霓虹石 @0、@3、@7，普通霓虹石方块光为 0。需要真实照亮环境时，优先询问是否使用 Structura 灯箱。灯箱默认方块光 15，并可配置颜色、边框、图案、亮度、闪烁、呼吸或红石模式。它不是霓虹石的替代外观，应该把灯箱位置列入灯具清单并检查实际方块光。创造免费，生存须在主背包或快捷栏备好未改名的对应成品，包括用锯台切好的 26 件普通白汉麻 Roof Tile。

先检查 `palette` 回执中 `lightbox.configurable` 为 `true`，`lightbox.block` 为 `structura:structura_panel_lightbox`，且该注册名在 `allowedMeta` 中允许色号 0。旧版的同名普通灯箱可能不支持定制。若检查未通过，请保留灯位。以下示例使用完整的 `lightbox` 配置，不需要额外填写方块名。

```json
{"ops":[{"op":"lightbox","from":[0,6,0],"color":65535,"frameColor":4539728,"pattern":0,"brightness":15,"mode":0,"period":40,"phase":0,"minimum":0}]}
```

`color` 和 `frameColor` 是 `0xRRGGBB` 的十进制值。`mode` 0 为常亮，1 为闪烁，2 为呼吸，3 为红石亮，4 为红石反相，5 为红石模拟亮度。`brightness` 和 `minimum` 是 0–15。灯箱是受限操作，不能通过图纸传任意 NBT。施工后必须检查灯箱配置和方块光。

## 3.5　不同风格共用同一对接方式

玩家可以把本案例的北岭外壳替换成流浪地球工业设施或战术设施。请先选一个主风格，再让 Agent 重新计算机器净空、层高、栈道和材料，不能把所有风格元素无条件叠加。三套风格档案位于 `Structura Builder` Skill 的 `references/style-profiles.md`。

## 4　预览，确认，再建造

如果接受上述预设，发给 Agent 第二条消息。

> 本次同意检修库表内的材料，包括黄线和只作装饰的橙色霓虹石。用同一 session 执行 bay.py preview，核对完整场地、缺料、斜面和朝向。告诉我世界、A、范围、数量、光照限制和图纸 SHA256。等我说施工再放。

```powershell
py -3 bay.py preview "$World" --session "$SessionId"
```

它会依次核对状态、材料、现场，再由游戏服务端预演。没有游戏内虚影。应见 ok=true、readyToBuild=true、missing={}、planned=491、placed=0。livingCount 若非零，先检查生物位置。sha256 由本地助手计算。保存响应，确认范围是 [-6,0,-12] 至 [6,7,-1]。仅 ok=true 仍可能缺料。

**收到玩家明确的施工指令后才执行下一段。** 可以说「按刚才预览的世界、A、会话和图纸施工一次，先复查现场和哈希。完成后逐格回读，报告斜面、净空和差异。遇到超时或变化就停下核对，不自动重试。」

```powershell
$ApprovedHash = '替换为刚才批准的预览中的 sha256'
& {
    $Preview = py -3 bay.py preview "$World" --session "$SessionId" | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0 -or !$Preview.ok -or !$Preview.readyToBuild -or $Preview.livingCount -ne 0) { throw '请核对现场与材料' }
    if ($Preview.sha256 -ne $ApprovedHash -or (Get-FileHash .\bay.json -Algorithm SHA256).Hash -ne $ApprovedHash) { throw '图纸已变更，请重新确认' }
    py -3 agent.py "$World" build .\bay.json --session "$SessionId"
}
```

检查施工回执 ok=true、placed=491 和会话、A、维度。先保存回执再执行下一步，新查询会更新 result.json。**只发一次 build**。bay.py 自身没有施工和撤销命令。哈希比对在助手侧进行，服务端会重新检查放置条件，协议 1 没有内置的预览批准锁。

大型图纸不能直接超过单批 512 格。先生成批次清单，或让 Agent 做 dry-run。`fill` 会保持实体体积切片，`slope` 和 `beam` 会保持升向，超长 `line` 会转成等价单格放置。

```powershell
py -3 agent.py "$World" split .\large.json --output .\large.batches.json
py -3 agent.py "$World" batch .\large.json --session "$SessionId"
py -3 agent.py "$World" batch .\large.json --build --session "$SessionId"
```

`batch --build` 每批都先预览，再施工，并把进度写入 `large.batch-state.json`。超时会标为未知，先核对 result.json 和现场，再决定是否继续。它不会自动重试，也不会把后续批次一起撤销。

## 5　怎么验收和撤销

```powershell
py -3 bay.py verify "$World" --session "$SessionId"
```

期望 ok=true、checked=1248、shapes=26、mismatchCount=0。它核对 491 个方块和 757 个空格，包括机位、通道、26 个斜面的基材、朝向、上下半楔、side 和 turn。差异示例里的 at 相对 A。先验收再放自己的机器，否则会报告占用。最后请在游戏里正看门楣、侧看斜撑，穿过两个门，确认没有锯齿、错色和碰撞问题。光照统计只含方块光，天光和视觉效果另看。

要撤销时先确认当前会话最新一批就是检修库，未另建其他内容，已获撤销指令。保留 A，别重选。生存先留出退料空间。

```powershell
py -3 agent.py "$World" status --session "$SessionId"
py -3 agent.py "$World" undo --session "$SessionId"
```

确认 ok=true、removed=491，再查原范围。预期 air=1248、unknown=0。verify 检查的是建成状态，撤销后用 inspect。

```powershell
py -3 agent.py "$World" inspect --from -6 0 -12 --to 6 7 -1 --session "$SessionId"
```

撤销按同一会话倒序，最多保留 16 批，无法按文件名选择。中途手改可能使撤销失败。完成后**空手潜行右键 A** 关闭。重选、退出、死亡、换维度、拆除或卸载定位块都会结束原会话和撤销记录。

## 6　没有教学包，或者想设计自己的建筑

把本版主包的副本当 ZIP 打开，提取 `assets/structura/agent/` 到独立工具目录。内有 agent.py、接口 README 和两张小图纸。先在目标世界空手右键 A，再从工具目录执行。这里以向东上升六步的连续斜梁为例，只做预览。

```powershell
$World = 'D:\GTNH-Test\saves\Structura_QA_Bay'
py -3 agent.py "$World" status
$SessionId = '替换为核实过的 session'
py -3 agent.py "$World" palette --session "$SessionId"
py -3 agent.py "$World" inspect --from 0 1 0 --to 5 7 0 --session "$SessionId"
py -3 agent.py "$World" preview .\beam.json --session "$SessionId"
```

示例的核心是一条指令。连续斜梁 6 步共 12 件屋面，下格放上半楔，上格放下半楔。单面斜坡用 slope。line 是整格线。

```json
{"ops":[{"op":"beam","from":[0,1,0],"rise":"east","length":6,"block":"chisel:hempcrete","meta":0}]}
```

自定义建筑可以这样告诉 Agent。

> 我已在目标测试世界标好 A、B。请读协议，确认两角和场地。做三台 5×5×5 的并排机位，每两台之间空 2 格，两侧各留 2 格，前后各留 3 格，顶部净空再加 2 格。先算内净尺寸，画出机位、检修道和接线层，别放机器。列出候选材料和受限形状，先做一个立面样段给我确认。分批输出独立图纸，每批预览并记录回执，未经同意不施工。

这一排内净宽至少 23 格，进深 11 格，净高 7 格，另加墙厚、结构和楼板。大建筑先空手右键 A，再空手潜行右键另一块定位方块 B，确认新会话后才开始。两角都在范围内且不能覆盖。每批最多放 512 格，每次检查最多 32,768 格，请求不超过 65,536 字节。为各批划分互不重叠的坐标，别把墙角算两遍。大型厂房先分区测量，再按层或跨分批，保留独立测试世界备份。

定制图纸使用 agent.py 的 preview/build 和 inspect --details，对照自己的坐标表验收。bay.py 的 preview 和 verify 只认识这座原样检修库。教学包中的 protocol.md 是完整接口说明，源码目录中对应上一级 README.md。

## 7　卡住时先查什么

| 现象 | 处理 |
| --- | --- |
| find 没有候选 | 确认实际实例的 saves、单人房主、已经空手右键、游戏没有暂停。已知存档路径时用 status 查原因。 |
| ready=false 或 pending=true | 检查心跳、已有请求和最近回执。保持游戏运行，不要删请求，不要开多个助手抢同一世界。 |
| session 变更 | 停用旧会话，重新核对世界、维度、选区和预览。 |
| canBuild=false、缺料或材料不可用 | 核对编辑权限、palette、模组及成品。缺少材料先征求替代意见。 |
| 检查有未知格或占位 | 靠近加载，再核对地板高度、草雪和实体。不要自动清理。 |
| 超时或中断 | 执行结果未知。先保留对应世界 structura-agent/result.json，核对 id 和 session，再查现场。别重复提交或直接撤销。 |
| 斜面或机位有差异 | 留下回执、相对坐标和游戏截图，核对基材、方向和占位。不要覆盖原结构。 |

### 按坐标自动放置 A/B

如果你已经知道两点绝对坐标，可以让 Agent 放置定位方块并自动选定 A/B，无需手动放方块：

```text
py -3 agent.py "$World" anchors --a 280 72 -320 --b 423 72 -190
```

必须先进入带本版 Structura 的单人世界。服务端只在两个目标为空、已加载、可编辑、无实体且没有方块实体时放置，生存模式会扣除两个未改名定位方块。成功后再运行 `status`，核对 A、B、维度和 session。

### 远距离坐标的确认传送

如果 A 或 B 所在区块未加载，单人房主会看到独立弹窗，无需点击聊天消息或输入指令。请关闭背包、机器界面和聊天框，回到游戏画面。弹窗显示 A、B 的绝对坐标、维度、选区中央的落点 X/Z 和剩余时间，不暂停世界。

- 选择“确认传送”后，服务器检查两端是否可放置，并在中央寻找安全落脚点。只主动预加载两个端点和落点所在的区块。传送成功后再次检查空位、权限和材料，再尝试放置。建筑施工需要另行预览和提交。
- 点击“取消”、按 Esc、关闭弹窗、换维度或等待三分钟均会结束请求。新的请求需要重新确认。工具最多等待 205 秒，以便读取过期回执。如果没有收到对应编号的回执，请先核对现场，避免重复放置。
- 两端已加载时，仍然直接检查并放置定位方块，无需传送。玩家手动点选 A、B 的方式不变。
