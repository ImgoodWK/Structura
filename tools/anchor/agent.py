"""通过单人世界的 structura-agent 文件夹与游戏交互，只使用 Python 标准库。"""
import argparse
import hashlib
import math
from contextlib import contextmanager
import json
import os
import shlex
from pathlib import Path
import sys
import tempfile
import time
import uuid


HEARTBEAT_MS = 15_000
REQUEST_MS = 20_000
MAX_BYTES = 65_536
WAIT_SECONDS = REQUEST_MS / 1000 + 2
# 服务端最迟可在请求发出 20 秒后开启 180 秒传送确认，再留 5 秒接收回执。
BOOTSTRAP_WAIT_SECONDS = 205
BUILD_LIMIT = 512


class AgentError(Exception):
    def __init__(self, code, message, **fields):
        super().__init__(message)
        self.output = dict(ok=False, error=code, message=message, **fields)


class Parser(argparse.ArgumentParser):
    def error(self, message):
        raise AgentError("usage", message)


def parse_args(argv):
    common = Parser(add_help=False)
    common.add_argument("--session", type=uuid.UUID, default=argparse.SUPPRESS,
                        help="只向指定的选区 UUID 提交，可放在子命令前后")
    parser = Parser(parents=[common], allow_abbrev=False,
                    description="Structura 本地定位工具。坐标相对 A，slope 默认仅预览。",
                    formatter_class=argparse.RawDescriptionHelpFormatter,
                    epilog="""示例（WORLD 指含 level.dat 的世界目录）
  python agent.py WORLD status
  python agent.py WORLD connect
  python agent.py WORLD anchors --a X Y Z --b X Y Z
  python agent.py WORLD palette
  python agent.py WORLD inspect --from -1 0 0 --to 4 5 2 --details
  python agent.py WORLD slope --rise east --length 6 --beam
  python agent.py WORLD preview plan.json
  python agent.py WORLD build plan.json --session 11111111-2222-3333-4444-555555555555
  python agent.py WORLD undo

计划使用 UTF-8 JSON，例如 {"ops":[{"op":"slope","from":[0,1,0],"rise":"east","length":6,"block":"chisel:hempcrete","meta":0,"upper":false}]}。
单点各轴范围为 ±16，两点范围含两个角。检查最多 32768 格，预览和施工最多 512 格。
预览后请核对 status 的 session，施工时可传同一 --session。""")
    parser.add_argument("world", type=Path, metavar="WORLD")
    sub = parser.add_subparsers(dest="command", required=True)

    def command(name, help_text):
        return sub.add_parser(name, parents=[common], allow_abbrev=False, help=help_text)

    command("status", "只读查看当前会话、心跳与待处理请求")
    command("connect", "输出可复制的一键连接信息，不写入世界")
    anchors = command("anchors", "在已加载的单人世界中按绝对坐标安全放置 A/B 定位方块")
    anchors.add_argument("--a", required=True, type=int, nargs=3, metavar=("X", "Y", "Z"))
    anchors.add_argument("--b", required=True, type=int, nargs=3, metavar=("X", "Y", "Z"))
    anchors.add_argument("--dimension", type=int, help="维度，省略时使用当前世界")
    command("palette", "查询可用材料")
    inspect = command("inspect", "读取选区或给定的相对范围")
    for flag in ("--from", "--to"):
        inspect.add_argument(flag, type=int, nargs=3, metavar=("X", "Y", "Z"))
    inspect.add_argument("--details", action="store_true")
    for name, description in (("preview", "预览计划"), ("build", "执行计划")):
        command(name, description).add_argument("plan", type=Path, metavar="PLAN.json")
    command("undo", "撤销上一次施工")
    split = command("split", "把大型图纸拆成兼容协议 1 的批次")
    split.add_argument("plan", type=Path, metavar="PLAN.json")
    split.add_argument("--output", type=Path, metavar="MANIFEST.json")
    split.add_argument("--max-cells", type=int, default=BUILD_LIMIT)
    batch = command("batch", "逐批预览或施工大型图纸，默认只预览")
    batch.add_argument("plan", type=Path, metavar="PLAN.json")
    batch.add_argument("--build", action="store_true", help="逐批预演后施工")
    batch.add_argument("--state", type=Path, metavar="STATE.json",
                       help="施工进度文件，默认与图纸同名 .batch-state.json")
    batch.add_argument("--max-cells", type=int, default=BUILD_LIMIT)
    slope = command("slope", "从 A 上方一格开始生成斜坡或连续斜梁")
    slope.add_argument("--rise", choices=("east", "west", "south", "north"), default="east")
    slope.add_argument("--length", type=int, default=6, help="斜坡长度 1–256，默认 6")
    slope.add_argument("--block", default="chisel:hempcrete", help="默认 chisel:hempcrete，可用材料见 palette")
    slope.add_argument("--meta", type=int, default=0, help="方块变体 0–15，默认 0")
    shape = slope.add_mutually_exclusive_group()
    shape.add_argument("--upper", action="store_true", help="使用上半楔")
    shape.add_argument("--beam", action="store_true", help="连续上下楔斜梁")
    slope.add_argument("--build", action="store_true", help="立即施工，省略时仅预览")
    return parser.parse_args(argv)


def unique_object(pairs):
    obj = dict(pairs)
    if len(obj) != len(pairs):
        raise ValueError("JSON 字段重复")
    return obj


def reject_constant(value):
    raise ValueError(f"无效的 JSON 数值 {value}")


def read_json(path):
    data = json.loads(path.read_text(encoding="utf-8-sig"), object_pairs_hook=unique_object,
                      parse_constant=reject_constant)
    if not isinstance(data, dict):
        raise ValueError(f"{path.name} 须为 JSON 对象")
    return data


def read_plan(path):
    """Read the intentionally small protocol-1 drawing envelope."""
    plan = read_json(path)
    ops = plan.get("ops")
    if (set(plan) != {"ops"} or not isinstance(ops, list) or not ops
            or not all(isinstance(op, dict) and isinstance(op.get("op"), str) for op in ops)):
        raise AgentError("plan", '计划应仅含非空操作列表 {"ops":[{"op":"…",…}]}')
    for op in ops:
        _op_meta(op)
    return plan


def _integer(value, name):
    if isinstance(value, bool) or not isinstance(value, int):
        raise AgentError("plan", f"{name} 须为整数")
    return value


def _point(value, name):
    if not isinstance(value, list) or len(value) != 3:
        raise AgentError("plan", f"{name} 须为三个整数坐标")
    return tuple(_integer(v, name) for v in value)


def _op_meta(op):
    kind = op.get("op")
    if kind not in {"place", "fill", "line", "slope", "beam", "lightbox"}:
        raise AgentError("plan", f"未知操作 {kind!r}")
    allowed = {
        "place": {"op", "block", "meta", "from"},
        "fill": {"op", "block", "meta", "from", "to"},
        "line": {"op", "block", "meta", "from", "to"},
        "slope": {"op", "block", "meta", "from", "length", "rise", "upper"},
        "beam": {"op", "block", "meta", "from", "length", "rise"},
        "lightbox": {"op", "from", "color", "frameColor", "pattern", "brightness", "mode", "period", "phase", "minimum"},
    }[kind]
    unknown = set(op) - allowed
    if unknown:
        raise AgentError("plan", f"{kind} 含未知字段 {sorted(unknown)!r}")
    start = _point(op.get("from"), "from")
    if kind == "lightbox":
        ranges = (("color", 0, 0xFFFFFF), ("frameColor", 0, 0xFFFFFF), ("pattern", 0, 3),
                  ("brightness", 0, 15), ("mode", 0, 5), ("period", 10, 400),
                  ("phase", 0, 99), ("minimum", 0, 15))
        for name, low, high in ranges:
            value = _integer(op.get(name), name)
            if not low <= value <= high:
                raise AgentError("plan", f"{name} 须为 {low}–{high}")
        if op["minimum"] > op["brightness"]:
            raise AgentError("plan", "minimum 不能大于 brightness")
        return kind, start, None, 1
    if not isinstance(op.get("block"), str) or not op["block"]:
        raise AgentError("plan", "block 须为非空注册名")
    meta = op.get("meta", 0)
    _integer(meta, "meta")
    if not 0 <= meta <= 15:
        raise AgentError("plan", "meta 须为 0–15")
    if kind == "place":
        return kind, start, None, 1
    if kind in {"fill", "line"}:
        end = _point(op.get("to"), "to")
        if kind == "fill":
            dimensions = tuple(abs(end[i] - start[i]) + 1 for i in range(3))
            return kind, start, end, dimensions[0] * dimensions[1] * dimensions[2]
        steps = max(abs(end[i] - start[i]) for i in range(3))
        return kind, start, end, steps + 1
    length = op.get("length")
    _integer(length, "length")
    if not 1 <= length <= 256:
        raise AgentError("plan", "length 须为 1–256")
    rise = op.get("rise")
    if rise not in {"east", "west", "south", "north"}:
        raise AgentError("plan", "rise 须为 east、west、south 或 north")
    return kind, start, None, length * (2 if kind == "beam" else 1)


def op_cells(op):
    return _op_meta(op)[3]


def _with_range(op, start, end):
    out = dict(op)
    out["from"] = list(start)
    out["to"] = list(end)
    return out


def _fill_chunks(op, limit):
    start, end = _point(op["from"], "from"), _point(op["to"], "to")
    lo = tuple(min(start[i], end[i]) for i in range(3))
    hi = tuple(max(start[i], end[i]) for i in range(3))

    def visit(a, b):
        dims = [b[i] - a[i] + 1 for i in range(3)]
        if dims[0] * dims[1] * dims[2] <= limit:
            yield _with_range(op, a, b)
            return
        axis = max(range(3), key=lambda i: dims[i])
        cut = dims[axis] // 2
        if cut < 1:
            raise AgentError("plan", "fill 无法拆成有效批次")
        mid = a[axis] + cut - 1
        b1, a2 = list(b), list(a)
        b1[axis] = mid
        a2[axis] = mid + 1
        yield from visit(a, tuple(b1))
        yield from visit(tuple(a2), b)

    yield from visit(lo, hi)


def _slope_chunks(op, limit):
    kind = op["op"]
    cells_per_step = 2 if kind == "beam" else 1
    max_len = min(256, limit // cells_per_step)
    if max_len < 1:
        raise AgentError("plan", "批次上限小于一个操作所需的格数")
    start = _point(op["from"], "from")
    delta = {"east": (1, 0, 0), "west": (-1, 0, 0),
             "south": (0, 0, 1), "north": (0, 0, -1)}[op["rise"]]
    length = op["length"]
    at = 0
    while at < length:
        count = min(max_len, length - at)
        out = dict(op)
        out["length"] = count
        out["from"] = [start[i] + (delta[i] if i != 1 else 1) * at for i in range(3)]
        yield out
        at += count


def split_operations(plan, max_cells=BUILD_LIMIT):
    """Yield protocol-1 operations whose expanded cell count fits max_cells.

    Splitting retains wedge direction and uses place operations only for a
    line that would otherwise be rounded differently after segmentation.
    """
    if isinstance(max_cells, bool) or not isinstance(max_cells, int) or not 1 <= max_cells <= BUILD_LIMIT:
        raise AgentError("usage", f"--max-cells 须为 1–{BUILD_LIMIT}")
    current, used = [], 0

    def flush():
        nonlocal current, used
        if current:
            batch = {"ops": current}
            yield batch, used
            current, used = [], 0

    def add(op):
        nonlocal current, used
        size = op_cells(op)
        if size > max_cells:
            raise AgentError("plan", "无法把单项操作拆成批次")
        if current and used + size > max_cells:
            yield from flush()
        current.append(op)
        used += size

    for source in plan["ops"]:
        kind, start, end, size = _op_meta(source)
        if kind == "fill":
            parts = _fill_chunks(source, max_cells) if size > max_cells else (source,)
        elif kind == "line" and size > max_cells:
            # Re-emit the exact rounded points rather than changing line interpolation.
            d = tuple(end[i] - start[i] for i in range(3))
            points = []
            for i in range(size):
                t = i / float(max(1, size - 1))
                # Java Math.round, used by Plan.java, is floor(value + .5).
                points.append(tuple(math.floor(start[j] + t * d[j] + .5) for j in range(3)))
            def places():
                for point in points:
                    item = dict(source)
                    item["op"] = "place"
                    item["from"] = list(point)
                    item.pop("to", None)
                    yield item
            parts = places()
        elif kind in {"slope", "beam"}:
            parts = _slope_chunks(source, max_cells)
        else:
            parts = (source,)
        for part in parts:
            yield from add(part)
    yield from flush()


def split_manifest(path, max_cells=BUILD_LIMIT):
    plan = read_plan(path)
    batches = []
    for index, (batch, count) in enumerate(split_operations(plan, max_cells), 1):
        batches.append({"id": f"batch-{index:04d}", "dependsOn": [] if index == 1 else [f"batch-{index-1:04d}"],
                        "planned": count, "ops": batch["ops"]})
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    return {"protocol": 1, "source": digest, "maxCells": max_cells, "batches": batches,
            "planned": sum(batch["planned"] for batch in batches)}


def payload(args):
    action = args.command
    if action == "inspect":
        start, end = getattr(args, "from"), args.to
        if (start is None) != (end is None):
            raise AgentError("usage", "--from 和 --to 需要一起指定")
        bounds = {} if start is None else {"from": start, "to": end}
        return dict(action=action, details=args.details, **bounds)
    if action == "slope":
        if not 1 <= args.length <= 256 or not 0 <= args.meta <= 15:
            raise AgentError("usage", "--length 须为 1–256，--meta 须为 0–15")
        op = {"op": "beam" if args.beam else "slope", "from": [0, 1, 0],
              "rise": args.rise, "length": args.length, "block": args.block, "meta": args.meta}
        if not args.beam:
            op["upper"] = args.upper
        return dict(action="build" if args.build else "preview", ops=[op])
    if action in ("build", "preview"):
        return dict(action=action, ops=read_plan(args.plan)["ops"])
    return dict(action=action)


def _write_json(path, data):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    temp = tempfile.NamedTemporaryFile(dir=path.parent, prefix=f".{path.name}.", suffix=".tmp", delete=False,
                                       mode="w", encoding="utf-8")
    try:
        with temp:
            json.dump(data, temp, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
            temp.write("\n")
            temp.flush()
            os.fsync(temp.fileno())
        Path(temp.name).replace(path)
    finally:
        Path(temp.name).unlink(missing_ok=True)


def _manifest_from(path, max_cells):
    manifest = split_manifest(path, max_cells)
    if not manifest["batches"]:
        raise AgentError("plan", "计划没有可施工的批次")
    return manifest


def now_ms():
    return time.time_ns() // 1_000_000


def session_state(folder, expected):
    state = read_json(folder / "session.json")
    if type(state.get("protocol")) is not int or state["protocol"] != 1:
        raise AgentError("protocol", "仅支持协议 1，请核对模组与脚本版本")
    if expected and state.get("session") != str(expected):
        raise AgentError("selection_changed", "选区已变更，请重新查看 status 并预览")
    reason = None
    if state.get("active") is not True:
        reason = "会话未启用，请在游戏中启用定位"
    else:
        sid = state.get("session")
        try:
            valid = isinstance(sid, str) and str(uuid.UUID(sid)) == sid
        except ValueError:
            valid = False
        if not valid:
            raise AgentError("session", "会话 UUID 无效")
        updated = state.get("updatedAt")
        if type(updated) is not int or abs(now_ms() - updated) > HEARTBEAT_MS:
            reason = "会话心跳过期或时间无效，请确认游戏正在运行并重新查看 status"
        elif state.get("bootstrap") is True:
            reason = "未选定定位方块"
    return state, reason


@contextmanager
def exclusive(folder):
    # 游戏可能先取走 request 再写 result，整个等待期内都要避免第二个客户端提交。
    if os.name == "nt":
        # CREATE_NEW + DELETE_ON_CLOSE，进程中断后系统也会释放文件。
        try:
            fd = os.open(folder / ".agent.busy", os.O_CREAT | os.O_EXCL | os.O_RDWR | os.O_TEMPORARY)
        except FileExistsError as exc:
            raise AgentError("busy", "已有客户端在等待回执") from exc
    else:
        import fcntl
        fd = os.open(folder, os.O_RDONLY)
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError as exc:
            os.close(fd)
            raise AgentError("busy", "已有客户端在等待回执") from exc
    try:
        yield
    finally:
        os.close(fd)


def publish(path, request):
    data = json.dumps(request, separators=(",", ":"), ensure_ascii=False, allow_nan=False).encode("utf-8")
    if len(data) > MAX_BYTES:
        raise AgentError("too_large", f"请求为 {len(data)} 字节，超过 {MAX_BYTES} 字节")
    temp = tempfile.NamedTemporaryFile(dir=path.parent, prefix=".agent-", suffix=".tmp", delete=False)
    try:
        with temp:
            temp.write(data)
            temp.flush()
            os.fsync(temp.fileno())
        # 两条路径都要求目标文件尚不存在，避免检查和发布之间出现新请求。
        if os.name == "nt":
            os.rename(temp.name, path)
        else:
            os.link(temp.name, path)
    except FileExistsError as exc:
        raise AgentError("pending", "已有待处理请求，已保留原文件") from exc
    finally:
        Path(temp.name).unlink(missing_ok=True)


def await_result(folder, request):
    deadline = time.monotonic() + WAIT_SECONDS
    while time.monotonic() < deadline:
        try:
            result = read_json(folder / "result.json")
        except (OSError, ValueError, RecursionError):
            result = {}
        if (result.get("session") == request["session"] and result.get("id") == request["id"]
                and type(result.get("ok")) is bool):
            return result
        time.sleep(0.1)
    raise AgentError("timeout", "未收到匹配的回执，执行结果未知。请核对 result.json 与游戏现场，勿盲目重试。",
                     id=request["id"], session=request["session"])


def submit(folder, expected, body):
    """Submit one protocol-1 request while holding the client-side lock."""
    path = folder / "request.json"
    with exclusive(folder):
        state, reason = session_state(folder, expected)
        if reason:
            raise AgentError("unavailable", reason)
        if body["action"] in ("build", "undo") and state.get("canBuild") is not True:
            raise AgentError("read_only", "游戏未授权施工或撤销，可先预览")
        if os.path.lexists(path):
            raise AgentError("pending", "已有待处理请求，即使过期也不会覆盖。请核对游戏与 result.json。")
        request = dict(session=state["session"], id=str(uuid.uuid4()), expiresAt=now_ms() + REQUEST_MS, **body)
        publish(path, request)
        return await_result(folder, request)


def submit_anchors(folder, expected, args):
    """Bootstrap the live bridge by asking the integrated server to place two empty anchors.

    This is deliberately separate from construction requests. It only works while the
    server advertises ``bootstrap=true`` and never replaces a non-air block.
    """
    offer_path = folder / "anchor-offer.json"
    try:
        offer = read_json(offer_path)
    except (OSError, ValueError, RecursionError) as exc:
        raise AgentError("unavailable", "游戏尚未发布自动锚点邀请，请先进入世界并等待接口出现") from exc
    if offer.get("protocol") != 1 or offer.get("active") is not True:
        raise AgentError("unavailable", "自动锚点邀请未启用")
    nonce = offer.get("nonce")
    expiry = offer.get("expiresAt")
    if not isinstance(nonce, str) or not nonce or type(expiry) is not int or expiry <= now_ms():
        raise AgentError("unavailable", "自动锚点邀请已过期，请重新查看游戏")
    if args.dimension is not None and args.dimension != offer.get("dimension"):
        raise AgentError("dimension", "指定维度与游戏当前维度不一致")
    path = folder / "anchor-request.json"
    with exclusive(folder):
        state = offer
        if list(args.a) == list(args.b):
            raise AgentError("anchors", "A 与 B 不能是同一坐标")
        if os.path.lexists(path):
            raise AgentError("pending", "已有待处理请求，请核对 result.json")
        request = dict(protocol=1, nonce=nonce, id=str(uuid.uuid4()),
                       expiresAt=min(now_ms() + REQUEST_MS, expiry), action="placeAnchors",
                       a=list(args.a), b=list(args.b),
                       dimension=state.get("dimension"))
        publish(path, request)
        return await_bootstrap_result(folder, request)


def await_bootstrap_result(folder, request):
    deadline = time.monotonic() + BOOTSTRAP_WAIT_SECONDS
    while time.monotonic() < deadline:
        try:
            result = read_json(folder / "anchor-result.json")
        except (OSError, ValueError, RecursionError):
            result = {}
        if result.get("id") == request["id"] and type(result.get("ok")) is bool:
            return result
        time.sleep(0.1)
    raise AgentError("timeout", "未收到自动锚点回执，请核对 anchor-result.json 与游戏现场，勿盲目重试。",
                     id=request["id"])


def _check_batch_reply(reply, action, batch):
    if reply.get("ok") is not True:
        raise AgentError("batch_failed", reply.get("message", "服务端批次失败"),
                         action=action, batch=batch["id"], response=reply)
    planned = batch["planned"]
    if reply.get("planned") != planned:
        raise AgentError("batch_mismatch", "服务端计划格数与本地批次不一致",
                         action=action, batch=batch["id"], expected=planned, response=reply)
    if action == "preview":
        if reply.get("placed") not in (0, None):
            raise AgentError("batch_mismatch", "预览回执意外包含已放置方块",
                             action=action, batch=batch["id"], response=reply)
    elif reply.get("placed") != planned or reply.get("missing") not in ({}, None):
        raise AgentError("batch_mismatch", "施工回执未完整放置本批次",
                         action=action, batch=batch["id"], response=reply)


def run_batches(args, folder, expected):
    manifest = _manifest_from(args.plan, args.max_cells)
    state_path = args.state or args.plan.with_name(args.plan.stem + ".batch-state.json")
    live, reason = session_state(folder, expected)
    if reason:
        raise AgentError("unavailable", reason)
    pinned = uuid.UUID(live["session"])
    state = None
    if args.build and state_path.exists():
        state = read_json(state_path)
        if state.get("source") != manifest["source"] or state.get("maxCells") != manifest["maxCells"]:
            raise AgentError("state", "进度文件与当前图纸或批次上限不匹配")
        if state.get("session") and state.get("session") != str(pinned):
            raise AgentError("selection_changed", "进度文件的会话已变更，请重新拆分并预览")
        if state.get("status") == "done":
            return dict(ok=True, action="batch", mode="build", resumed=True,
                        state=str(state_path), batches=len(manifest["batches"]),
                        next=state.get("next", len(manifest["batches"])), responses=state.get("responses", []))
    next_index = int(state.get("next", 0)) if state else 0
    if next_index < 0 or next_index > len(manifest["batches"]):
        raise AgentError("state", "进度文件的 next 无效")
    responses = list(state.get("responses", [])) if state else []
    mode = "build" if args.build else "preview"
    for index, batch in enumerate(manifest["batches"]):
        if args.build and index < next_index:
            continue
        try:
            preview = submit(folder, pinned, {"action": "preview", "ops": batch["ops"]})
            _check_batch_reply(preview, "preview", batch)
            item = {"id": batch["id"], "planned": batch["planned"], "preview": preview}
            if args.build:
                built = submit(folder, pinned, {"action": "build", "ops": batch["ops"]})
                _check_batch_reply(built, "build", batch)
                item["build"] = built
                responses.append(item)
                next_index = index + 1
                _write_json(state_path, {"protocol": 1, "source": manifest["source"],
                                         "maxCells": manifest["maxCells"], "session": str(pinned),
                                         "status": "done" if next_index == len(manifest["batches"])
                                         else "active", "next": next_index, "responses": responses})
            else:
                responses.append(item)
        except AgentError as error:
            if args.build:
                _write_json(state_path, {"protocol": 1, "source": manifest["source"],
                                         "maxCells": manifest["maxCells"], "session": str(pinned),
                                         "status": "unknown" if error.output.get("error") == "timeout" else "failed",
                                         "next": next_index, "failedBatch": batch["id"],
                                         "responses": responses, "error": error.output})
                fields = dict(error.output)
                code, message = fields.pop("error"), fields.pop("message", "批次失败")
                fields.update(batch=batch["id"], state=str(state_path))
                raise AgentError(code, message, **{k: v for k, v in fields.items() if k != "ok"}) from error
            raise
    return dict(ok=True, action="batch", mode=mode, source=manifest["source"],
                batches=len(manifest["batches"]), planned=manifest["planned"],
                responses=responses, state=(str(state_path) if args.build else None),
                next=next_index if args.build else len(manifest["batches"]),
                dryRun=not args.build)


def shell_argument(value):
    """Quote one path for the shell used by the local tool.

    The connection string is intended to be copied from the JSON result.  Keep
    it conservative on Windows (the supported game platform) while retaining
    a valid POSIX form for the standalone tool tests and Linux development.
    """
    value = str(value)
    if os.name == "nt":
        return '"' + value.replace('"', '\\"') + '"'
    return shlex.quote(value)


def connection_info(world, state, reason):
    """Return copyable local-tool bootstrap data without changing protocol 1.

    ``status`` remains the source of truth.  This is deliberately extra JSON
    metadata, so protocol-1 clients that ignore unknown fields keep working.
    """
    world_path = world.resolve()
    script_path = Path(__file__).resolve()
    info = {
        "protocol": state.get("protocol"),
        "world": str(world_path),
        "folder": str(world_path / "structura-agent"),
        "tool": str(script_path),
        "statusCommand": "python {tool} {world} status".format(
            tool=shell_argument(script_path), world=shell_argument(world_path)),
    }
    session = state.get("session")
    if isinstance(session, str):
        try:
            if str(uuid.UUID(session)) == session:
                info["session"] = session
                info["statusCommand"] += " --session " + session
        except ValueError:
            pass
    info["ready"] = not bool(reason)
    if reason:
        info["message"] = reason
    return info


def run(args):
    if args.command == "split":
        if args.max_cells < 1 or args.max_cells > BUILD_LIMIT:
            raise AgentError("usage", f"--max-cells 须为 1–{BUILD_LIMIT}")
        manifest = _manifest_from(args.plan, args.max_cells)
        if args.output:
            _write_json(args.output, manifest)
            result = dict(ok=True, action="split", manifest=str(args.output))
            result.update({k: manifest[k] for k in ("source", "maxCells", "batches", "planned")})
            return result
        return dict(ok=True, action="split", **manifest)
    folder = args.world.resolve(strict=True) / "structura-agent"
    if not folder.is_dir() or folder.resolve(strict=True) != folder:
        raise AgentError("folder", "请指定已启用定位的世界目录，structura-agent 须为其直接子目录")
    path = folder / "request.json"
    expected = getattr(args, "session", None)
    if args.command in ("status", "connect"):
        state, reason = session_state(folder, expected)
        pending = os.path.lexists(path)
        busy = os.path.lexists(folder / ".agent.busy") if os.name == "nt" else False
        out = dict(state, ok=True, ready=not (reason or pending or busy), pending=pending,
                   statusMessage=reason)
        # Keep the long-standing status payload unchanged for strict protocol-1
        # consumers.  The opt-in connect command carries the extra bootstrap
        # object for callers that want a copyable command.
        if args.command == "connect":
            out["connect"] = connection_info(args.world, state, reason)
        return out
    if args.command == "anchors":
        return submit_anchors(folder, expected, args)
    if args.command == "batch":
        return run_batches(args, folder, expected)
    body = payload(args)
    return submit(folder, expected, body)


def main(argv=None):
    try:
        output = run(parse_args(argv))
        code = 0 if output["ok"] else 1
    except AgentError as exc:
        output, code = exc.output, 2
    except (OSError, ValueError, RecursionError) as exc:
        output, code = dict(ok=False, error="file", message=str(exc)), 2
    except KeyboardInterrupt:
        output = dict(ok=False, error="interrupted", message="操作中断，若已提交请核对回执，勿盲目重试。")
        code = 2
    print(json.dumps(output, ensure_ascii=False, separators=(",", ":")))
    return code


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
