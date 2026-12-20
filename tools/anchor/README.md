# Structura 实时定位接口 · 协议 1

适用于单人存档本机房主。首次安装含接口的模组需要启动一次，此后换图纸、查现场和施工都可以在游戏运行中完成。游戏无需 Python 或模型密钥。AI 在游戏外理解对话，本机工具通过存档目录内的 `structura-agent` 与游戏交换 JSON。不要把存档或凭据上传给接口。

## 指给 AI 看

1. 两块构筑原坯、一枚指南针和一份红石粉无序合成两个 **AI 定位方块**，或在创造栏取用 `structura:structura_agent_anchor`。放下方块本身不会开启接口。
2. 空手右键选 A。单点范围是各轴 ±16，按世界高度裁剪。空手潜行右键另一块选 B，范围改成两点的闭区间，包含两端。双点可逆序、同高、同轴。A、B 均不可被计划覆盖。
3. 请本机助手针对聊天提示的存档操作。比如“看看 A 周围有多少照明、怪物和岩浆”“从 A 上方朝东建六步白色汉麻斜梁”“撤销刚才那批”。保持单人世界运行，Esc 菜单会暂停，切出时可用 F3+P 切换失焦暂停。
4. 空手潜行右键 A 立即关闭。重选、拆除任一定位块、锚点卸载、死亡、换维度或离开世界也会结束会话。定位块随存档保留，再次点选生成新会话。**先撤销再重选**。只在信任本机工具时启用，能写入该目录的程序在会话中可以请求施工。

## 动工前先选材

请助手先核实定位范围和当前存档的 `palette`，按建筑用途列出实际需要的颜色和可用方块。一次确认下面几组，沿用玩家已指定的选项。推荐方案要说明主要效果和限制，缺少指定材料时请玩家决定替代方案。

| 要确认的部位 | 推荐时列清的内容 |
| --- | --- |
| 墙面、标牌、框架、斜面 | 每种颜色对应的注册名和色号。同色连续面统一基材，包括形状内的基材。贴花需要换底板时先说明。 |
| 楼板、楼梯、机位和标线 | 地面是否沿用墙材，色带和指示图案用什么材料，机位需要的净宽、深度和高度。 |
| 主窗、天窗、侧窗和通道 | 逐面指定玻璃种类、颜色和透明度。多层玻璃也要核对内外层。 |
| 灯具和装饰 | 列出 Structura 可定制灯箱、其他发光种类、色号及方块光。区分只让自身看起来亮的材料与能照亮邻格的光源。 |

将选定材料对应到图纸再预览，先检查代表性小样。施工后分面用 `inspect --details` 对照方块、形状和方块光。协议 1 只支持普通屋面坡和斜梁等下文列出的操作。离线样例中的定制形状、发光半砖和贴花不能直接发给实时接口。

## 给本机 Agent 的调用顺序

工具随主包放在 `assets/structura/agent/`。也可直接使用项目的 `proj/tools/anchor/agent.py`，需 Python 3.9 或更新版本，无第三方依赖。下例在工具目录执行，WORLD 是含 level.dat 的存档目录，SESSION 是 status 返回的当前 session。路径有空格时加引号。

首次连接可直接运行 `python agent.py WORLD connect`。它只读取当前会话，并在结果的 `connect` 对象中返回协议号、存档目录、工具路径、session 和可复制的 `statusCommand`。后续 inspect、palette、preview、build、undo 仍使用原有命令和同一 `--session`。`connect` 不创建 request，也不会改变游戏状态。旧版工具和协议 1 服务端会忽略这个额外对象。

```text
python agent.py WORLD status
python agent.py WORLD connect
python agent.py WORLD inspect --session SESSION
python agent.py WORLD inspect --from -2 -1 -2 --to 6 8 2 --details --session SESSION
python agent.py WORLD palette --session SESSION
python agent.py WORLD slope --beam --rise east --length 6 --session SESSION
python agent.py WORLD slope --beam --rise east --length 6 --session SESSION --build
python agent.py WORLD inspect --from 0 1 0 --to 5 7 0 --details --session SESSION
python agent.py WORLD undo --session SESSION
```

- 确认 `ready=true`，核对世界名、维度、A、B 和 `canBuild`。状态中的 a/b/min/max 是绝对坐标。请求及结果中的 from、to、at 都是相对 A 的 [X,Y,Z]，东 +X，上 +Y，南 +Z。A 上一格是 [0,1,0]。无论倒序还是跨负坐标都不要改用 min 作原点。
- 先查现场再预览。预览只计算计划、占位和材料，不会在世界中显示虚影。核对 planned、materials、missing 及边界。收到建造指令后用同一会话和同一计划施工。仅询问现场时只读。所有写入均由服务端在执行时重新检查。成功后用 inspect 复查重点位置。
- `slope` 默认预览六步东升的普通下半楔，默认材料为白色汉麻。加 `--upper` 改上半楔，加 `--beam` 改连续斜梁，二选一。加 `--build` 才施工。没有 Chisel 时可用 `--block minecraft:stone`。无 ArchitectureCraft 时，单坡和斜梁会报错，先说明情况再决定是否用整格阶梯线。
- 创造免费。生存按格从主背包和快捷栏扣未改名的对应成品，斜坡须用锯台切好的普通 Roof Tile，材料必须匹配。预览返回 `missing`，非空时先补材料。撤销在同一会话内逐批倒序进行，保留最近 16 批。仅当方块、元数据及方块实体内容仍匹配，且退料能全部放下，才撤回。无法识别被替换成完全相同状态的方块。
- 每批最多 512 格，只填已加载的空位。拒绝覆盖、重叠操作、界外坐标、受保护区域及实体碰撞。大建筑分批提交，按批核对回执。各批独立，后续失败不会撤销先前批次。不要在运行中改写 region、level.dat 或其他游戏存档文件。
- 施工与撤销沿用构件工具的方块同步方式，避免主动触发范围外的连锁更新。如果玩家后来在结构上装了火把、红石或堆了沙砾，请先移开再撤销，否则可能暂时悬空或延迟更新。

## 图纸

```text
python agent.py WORLD preview beam.json --session SESSION
python agent.py WORLD build beam.json --session SESSION
python agent.py WORLD preview pavilion.json --session SESSION
python agent.py WORLD build pavilion.json --session SESSION
```

### 大型图纸的分批施工

协议 1 的服务端每次最多接受 512 格。工具层可以在不改变原图纸和协议请求的前提下生成分批清单。`split` 只读图纸并写本地 JSON，不接触世界：

```text
python agent.py WORLD split pavilion.json --output pavilion.batches.json
```

清单中的每批带有 `id`、`dependsOn`、`planned` 和仍兼容协议 1 的 `ops`。`fill` 会沿最长边递归分片，坡和斜梁保持升向并移动起点，超长 `line` 使用等价的逐格 `place`，避免改变取整结果。默认上限为 512 格，可以用 `--max-cells` 进一步降低上限。

`batch` 默认是安全 dry-run。它按依赖顺序逐批发送 `preview`，核对服务端 `planned`、`placed` 和材料回执，不会放置方块：

```text
python agent.py WORLD batch pavilion.json --session SESSION
```

加 `--build` 后，每批仍先预演，再单独施工并核对 `placed == planned` 且 `missing` 为空。每个成功批次会原子更新旁边的 `pavilion.batch-state.json`，其中 `next` 是下一批索引。中途失败或超时会保留 `failedBatch`，超时状态标为 `unknown`，不要盲目重试。修复现场后用同一图纸和状态文件再次运行即可从 `next` 继续。也可以用 `--state PATH` 指定进度文件。协议层仍只收到原有的 `preview` 或 `build` 请求，服务端的 512 格、占位、材料、碰撞和回执检查保持不变。

两个例子分别在空场测试。示例 `beam.json` 等价于六步东升连续斜梁。示例 `pavilion.json` 是有坡顶和灯带的四柱亭，A 设在西北底角，B 在 A 以东 8、上方 7、以南 8 格。占地 9×9，高 8 格，计划 127 格，其中 72 格为屋面。两图均需 Chisel 和 ArchitectureCraft。

图纸为 UTF-8 JSON，顶层只有 `ops` 数组。普通操作必填 `op`、`from`、`block`，block 用 palette 中的完整注册名，meta 可省略，默认 0。`maxMeta` 是兼容旧客户端的上限，优先按 `allowedMeta` 返回的精确元数据数组选材（霓虹石当前只开放 0、3、7）；`blockLight` 按 `注册名@meta` 返回实际方块光。每个坐标恰好写一次。`lightbox` 是唯一的受限方块实体操作，它使用 `from`、`color`、`frameColor`、`pattern`、`brightness`、`mode`、`period`、`phase`、`minimum` 配置 Structura 灯箱，范围以 palette 返回的 lightbox 能力为准。程序不会执行命令、任意代码或传入任意 NBT。

| op | 额外字段 | 几何 |
| --- | --- | --- |
| place | 无 | 一格 |
| fill | to | 实心长方体，含两端 |
| line | to | 沿最长轴取整，画三维整格线，含两端 |
| slope | rise、length、可选 upper | 从低端开始，每步水平一格并上升一格，长度包含起点 |
| beam | rise、length | 每列下格为上半楔，上格为下半楔，组成连续 45 度斜梁 |
| lightbox | color、frameColor、pattern、brightness、mode、period、phase、minimum | 放置并配置一个 `structura:structura_panel_lightbox@0`，亮度 0–15，可作为真实环境光源 |

配置前核对 `palette.lightbox.configurable` 为 `true`，且 `palette.lightbox.block` 为 `structura:structura_panel_lightbox`，在 `allowedMeta` 中能查到该注册名的色号 0。旧版也可能有同名普通灯箱。若缺少定制能力或注册名不符，请保留灯位。图纸中的 `lightbox` 操作由游戏指定方块，不传 `block` 或 `meta`。

## 北岭建造约定

ArchitectureCraft 1.12.19 的普通屋面是 Shape=0。使用原生形状块及 TileShape。BaseName 是完整基材注册名，BaseData 是基材的元数据。物品 damage 为 0，锯台普通成品只有 Shape、BaseName 和 BaseData。上半楔指实心部分在斜面上方，升向依旧按坡面升高的方向描述。接口直接使用 rise 和 upper，勿自行传入 NBT。下表给出放置后可核验的 (side, turn)，数字 0 可能在序列化时省略。

| rise 升向 | 下半楔 | 上半楔 |
| --- | --- | --- |
| east 东 +X | (0,1) | (1,3) |
| west 西 -X | (0,3) | (1,1) |
| south 南 +Z | (0,0) | (1,0) |
| north 北 -Z | (0,2) | (1,2) |

北岭装配站的加厚斜梁从下到上为上半楔、整块、下半楔。可在同一列用 upper=true 的 slope、整格 line 和 upper=false 的 slope 分别从 Y、Y+1、Y+2 起步，长度与升向一致。普通 beam 省去中间整块。Chisel 汉麻混凝土 `chisel:hempcrete` 的白、浅灰、灰、黑为 0、8、7、15。白色顶灯板 `structura:structura_light_panel` 发光 15，`chisel:neonite` 在北岭实测为 0，适合点缀。钢材可用 `structura:structura_brushed_steel`。可用清单以当前存档的 palette 为准。

## 现场结果与文件格式

- inspect 默认读取 A 各轴前后 6 格，或整个双点选区。大于 32768 格时同时用 --from 和 --to 分片读取。blocks 按注册名@meta 计数。unknown 是未加载格数，不算空气。risks 给出液体、火、敌对生物等计数及相对位置示例，tileEntity 代表有数据的格子。living 仅给前 32 个非玩家生物种类与所在格。blockLight 统计方块光，不含天空光，请勿仅凭黑暗程度断定会刷怪。
- --details 增加 palette、rle、blockLight.levels、architecture。按 Y、Z、X 从小到大展开，X 变化最快。rle 为交替的零基材料索引和连续长度，-1 表示未知。光照为同序十六进制字符，? 表示未知。architecture 只列前 256 格并标明截断。没有背包明细、聊天内容或原始方块实体数据。
- 游戏约每 5 秒刷新 session.json，每 5 个服务端 tick 检查一次 request.json。请求不超过 65536 字节，顶层字段为 session、id、expiresAt、action 及动作参数。id 为新的小写规范 UUID，expiresAt 为当前时间加 20000 毫秒的 Unix 毫秒时间戳。动作 inspect 可带 from、to、details，preview/build 带 ops，palette/undo 无参数。
- 等待 result.json 中 session 与 id 都匹配再读 ok。工具退出码 0 为正常返回，1 为动作失败，2 为工具错误。过期、重复和选区已变的请求会被拒绝。超时后先核对回执和现场，避免重复施工。若提示游戏暂停，先返回世界让服务端继续运行。

### 按坐标自动放置 A/B

玩家可以继续手动放置并空手选点。需要按地图坐标选点时，先用带本版 Structura 的单人客户端进入世界，等待 `structura-agent/anchor-offer.json` 出现，再在本机运行：

```text
python agent.py "WORLD" anchors --a 280 72 -320 --b 423 72 -190
```

`anchors` 只接受游戏发布的一次性邀请。服务端会在同一个集成服务器 tick 中重新校验单人房主、当前维度、区块已加载、两个目标都是空气、没有方块实体或实体、玩家可编辑且能挖掘。生存模式还要有两个未改名的 `structura:structura_agent_anchor`，创造模式免费。任一点失败都会回滚另一点，绝不覆盖现有方块。成功后服务端自动选定 A/B 并生成普通 `session.json`，随后照常使用 `status`、`palette`、`inspect`、`preview` 和 `build`。坐标是绝对世界坐标，不能用相对 A 的偏移替代。

自动放置不会绕过运行中的游戏，也不会直接修改 region 文件。邀请和回执分别使用 `anchor-offer.json`、`anchor-request.json`、`anchor-result.json`，有效期很短且 nonce 只能使用一次。

### 远距离坐标的确认传送

如果 A 或 B 所在区块未加载，单人房主会看到独立弹窗，无需点击聊天消息或输入指令。请关闭背包、机器界面和聊天框，回到游戏画面。弹窗显示 A、B 的绝对坐标、维度、选区中央的落点 X/Z 和剩余时间，不暂停世界。

- 选择“确认传送”后，服务器检查两端是否可放置，并在中央寻找安全落脚点。只主动预加载两个端点和落点所在的区块。传送成功后再次检查空位、权限和材料，再尝试放置。建筑施工需要另行预览和提交。
- 点击“取消”、按 Esc、关闭弹窗、换维度或等待三分钟均会结束请求。新的请求需要重新确认。工具最多等待 205 秒，以便读取过期回执。如果没有收到对应编号的回执，请先核对现场，避免重复放置。
- 两端已加载时，仍然直接检查并放置定位方块，无需传送。玩家手动点选 A、B 的方式不变。
