"""通过单人世界的 structura-agent 文件夹与游戏交互，只使用 Python 标准库。"""
import argparse
from contextlib import contextmanager
import json
import os
from pathlib import Path
import sys
import tempfile
import time
import uuid


HEARTBEAT_MS = 15_000
REQUEST_MS = 20_000
MAX_BYTES = 65_536
WAIT_SECONDS = REQUEST_MS / 1000 + 2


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
    command("palette", "查询可用材料")
    inspect = command("inspect", "读取选区或给定的相对范围")
    for flag in ("--from", "--to"):
        inspect.add_argument(flag, type=int, nargs=3, metavar=("X", "Y", "Z"))
    inspect.add_argument("--details", action="store_true")
    for name, description in (("preview", "预览计划"), ("build", "执行计划")):
        command(name, description).add_argument("plan", type=Path, metavar="PLAN.json")
    command("undo", "撤销上一次施工")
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
        plan = read_json(args.plan)
        ops = plan.get("ops")
        if (set(plan) != {"ops"} or not isinstance(ops, list) or not ops
                or not all(isinstance(op, dict) and isinstance(op.get("op"), str) for op in ops)):
            raise AgentError("plan", '计划应仅含非空操作列表 {"ops":[{"op":"…",…}]}')
        return dict(action=action, ops=ops)
    return dict(action=action)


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


def run(args):
    folder = args.world.resolve(strict=True) / "structura-agent"
    if not folder.is_dir() or folder.resolve(strict=True) != folder:
        raise AgentError("folder", "请指定已启用定位的世界目录，structura-agent 须为其直接子目录")
    path = folder / "request.json"
    expected = getattr(args, "session", None)
    if args.command == "status":
        state, reason = session_state(folder, expected)
        pending = os.path.lexists(path)
        busy = os.path.lexists(folder / ".agent.busy") if os.name == "nt" else False
        return dict(state, ok=True, ready=not (reason or pending or busy), pending=pending, statusMessage=reason)
    body = payload(args)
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
