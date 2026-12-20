"""Run with python -B test_agent.py. All world and game files are temporary."""
from contextlib import redirect_stdout
import io
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
import unittest
from unittest import mock
import uuid

import agent


class AgentTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.world = Path(temp.name) / "定位 测试"
        self.folder = self.world / "structura-agent"
        self.folder.mkdir(parents=True)
        self.request = self.folder / "request.json"
        self.result = self.folder / "result.json"
        self.sid = str(uuid.uuid4())
        self.plan = Path(temp.name) / "图纸.json"
        self.write(self.plan, {"ops": [{"op": "place", "from": [1, 2, 3], "block": "minecraft:stone"}]})
        self.session()

    @staticmethod
    def write(path, data):
        path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")

    def session(self, **changes):
        state = dict(protocol=1, active=True, session=self.sid, dimension=-1, a=[-1, 64, 2],
                     min=[-17, 48, -14], max=[15, 80, 18], canBuild=True, architectureCraft=True,
                     updatedAt=agent.now_ms())
        state.update(changes)
        self.write(self.folder / "session.json", state)

    def cli(self, *args, code=0):
        output = io.StringIO()
        with redirect_stdout(output):
            actual = agent.main([str(self.world), *map(str, args)])
        data = json.loads(output.getvalue())
        self.assertEqual(actual, code, data)
        self.assertIs(data["ok"], code == 0)
        return data

    def exchange(self, *args, ok=True):
        received = {}

        def game(_):
            self.assertFalse(received, "客户端重复提交或忽略了匹配的回执")
            received.update(agent.read_json(self.request))
            self.request.unlink()
            self.write(self.result, dict(session=self.sid, id=received["id"], ok=ok, note="模拟回执"))

        start = agent.now_ms()
        with mock.patch.object(agent.time, "sleep", side_effect=game):
            response = self.cli(*args, code=0 if ok else 1)
        self.assertEqual(response["note"], "模拟回执")
        self.assertEqual(received.pop("session"), self.sid)
        self.assertEqual(str(uuid.UUID(received.pop("id"))), response["id"])
        expires = received.pop("expiresAt")
        self.assertLessEqual(start + 20_000, expires)
        self.assertLessEqual(expires, agent.now_ms() + 20_000)
        self.assertEqual({p.name for p in self.folder.iterdir()}, {"result.json", "session.json"})
        return received

    def test_status_is_read_only(self):
        status = self.cli("status")
        self.assertTrue(status["ready"])
        self.assertEqual(status["session"], self.sid)
        self.assertEqual(status["a"], [-1, 64, 2])
        self.assertEqual([p.name for p in self.folder.iterdir()], ["session.json"])

    def test_connect_is_copyable_and_read_only(self):
        info = self.cli("connect")["connect"]
        self.assertEqual(info["protocol"], 1)
        self.assertEqual(info["session"], self.sid)
        self.assertEqual(Path(info["world"]), self.world.resolve())
        self.assertIn(" status --session " + self.sid, info["statusCommand"])
        self.assertEqual([p.name for p in self.folder.iterdir()], ["session.json"])

    def test_cli_waits_on_disk(self):
        # Run the unmodified CLI in a separate process. This test acts as the game.
        self.write(self.result, dict(session=self.sid, id=str(uuid.uuid4()), ok=True, note="旧结果"))
        args = [sys.executable, "-B", agent.__file__, self.world, "preview", self.plan, "--session", self.sid]
        with subprocess.Popen(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE, encoding="utf-8") as cli:
            try:
                deadline = time.monotonic() + 5
                while not self.request.exists() and cli.poll() is None and time.monotonic() < deadline:
                    time.sleep(0.01)
                self.assertTrue(self.request.exists())
                submitted = agent.read_json(self.request)
                self.assertEqual(submitted["action"], "preview")
                self.assertEqual(submitted["ops"], agent.read_json(self.plan)["ops"])
                self.request.unlink()
                reply = dict(ok=True, id=submitted["id"], session=self.sid, note="测试回执")
                temp = self.folder / "result.tmp"
                self.write(temp, reply)
                temp.replace(self.result)
                stdout, stderr = cli.communicate(timeout=5)
                self.assertEqual(cli.returncode, 0, stderr)
                self.assertEqual(json.loads(stdout), reply)
            finally:
                if cli.poll() is None:
                    cli.kill()
                    cli.wait()

    def test_no_world_files_created(self):
        self.world = self.world.parent / "没有定位"
        self.world.mkdir()
        self.assertEqual(self.cli("inspect", code=2)["error"], "folder")
        self.assertEqual(list(self.world.iterdir()), [])

    def test_invalid_sessions(self):
        for state in (dict(active=False), dict(updatedAt=agent.now_ms()-16_000),
                      dict(updatedAt=agent.now_ms()+60_000)):
            self.session(**state)
            self.assertFalse(self.cli("status")["ready"])
            self.assertEqual(self.cli("inspect", code=2)["error"], "unavailable")
        for protocol in (2, True, "1", None):
            self.session(protocol=protocol)
            self.assertEqual(self.cli("status", code=2)["error"], "protocol")
            self.assertEqual(self.cli("undo", code=2)["error"], "protocol")
        self.session(session="invalid")
        self.cli("slope", "--build", code=2)
        self.assertFalse(self.request.exists())

    def test_session_pin(self):
        wrong = str(uuid.uuid4())
        for args in (("undo", "--session", wrong), ("--session", wrong, "undo")):
            self.assertEqual(self.cli(*args, code=2)["error"], "selection_changed")
        self.assertEqual(self.exchange("--session", self.sid, "undo"), {"action": "undo"})
        self.assertEqual(self.exchange("palette", "--session", self.sid), {"action": "palette"})

    def test_inspect(self):
        self.assertEqual(self.exchange("inspect"), {"action": "inspect", "details": False})
        self.assertEqual(self.exchange("inspect", "--from", -2, 0, 1, "--to", 2, 1, -2, "--details"),
                         {"action": "inspect", "from": [-2, 0, 1], "to": [2, 1, -2], "details": True})
        self.cli("inspect", "--to", 1, 2, 3, code=2)

    def test_slope_and_beam(self):
        expected = {"op": "slope", "from": [0, 1, 0], "rise": "east", "length": 6,
                    "block": "chisel:hempcrete", "meta": 0, "upper": False}
        self.assertEqual(self.exchange("slope"), {"action": "preview", "ops": [expected]})
        expected.update(upper=True, rise="north", length=3, block="minecraft:stone", meta=2)
        self.assertEqual(self.exchange("slope", "--upper", "--rise", "north", "--length", 3,
                                       "--block", "minecraft:stone", "--meta", 2, "--build"),
                         {"action": "build", "ops": [expected]})
        beam = self.exchange("slope", "--beam")["ops"][0]
        self.assertEqual(beam["op"], "beam")
        self.assertNotIn("upper", beam)
        self.cli("slope", "--beam", "--upper", code=2)
        self.cli("slope", "--length", 257, code=2)
        self.cli("slope", "--meta", -1, code=2)

    def test_lightbox_examples_use_registered_name(self):
        tools = Path(__file__).resolve().parent
        block = "structura:structura_panel_lightbox"
        for path in (tools / "README.md", tools / "quickstart" / "README.md"):
            with self.subTest(path=path):
                guide = path.read_text(encoding="utf-8")
                self.assertIn(f"`{block}@0`", guide)
                self.assertEqual(set(re.findall(r"structura:\w*panel_lightbox\b", guide)), {block})

    def test_lightbox_plan_is_validated_and_counted(self):
        plan = self.plan.with_name("灯箱.json")
        self.write(plan, {"ops": [{"op": "lightbox", "from": [1, 2, 3],
                                   "color": 65535, "frameColor": 4539728, "pattern": 0,
                                   "brightness": 15, "mode": 0, "period": 40,
                                   "phase": 0, "minimum": 0}]})
        self.assertEqual(agent.op_cells(agent.read_json(plan)["ops"][0]), 1)
        received = self.exchange("preview", plan)
        self.assertEqual(received["ops"], agent.read_json(plan)["ops"])
        with self.assertRaises(agent.AgentError):
            agent.op_cells(dict(received["ops"][0], block="structura:structura_panel_lightbox"))
        invalid = dict(agent.read_json(plan)["ops"][0], minimum=16)
        with self.assertRaises(agent.AgentError):
            agent.op_cells(invalid)

    def test_plan_and_game_failure(self):
        for command in ("preview", "build"):
            self.assertEqual(self.exchange(command, self.plan), dict(action=command, **agent.read_json(self.plan)))
        self.exchange("undo", ok=False)

    def test_split_keeps_geometry_under_batch_limit(self):
        plan = self.plan.with_name("大型.json")
        self.write(plan, {"ops": [
            {"op": "fill", "from": [0, 0, 0], "to": [9, 9, 9], "block": "minecraft:stone"},
            {"op": "beam", "from": [0, 20, 0], "rise": "east", "length": 256,
             "block": "chisel:hempcrete", "meta": 0},
            {"op": "line", "from": [0, 40, 0], "to": [0, 40, 600], "block": "minecraft:glass"}
        ]})
        manifest = agent.split_manifest(plan)
        self.assertEqual(manifest["planned"], 1000 + 512 + 601)
        self.assertGreater(len(manifest["batches"]), 3)
        self.assertTrue(all(batch["planned"] <= 512 for batch in manifest["batches"]))
        self.assertEqual(manifest["batches"][0]["dependsOn"], [])
        self.assertEqual(manifest["batches"][1]["dependsOn"], [manifest["batches"][0]["id"]])
        beam_ops = [op for batch in manifest["batches"] for op in batch["ops"] if op["op"] == "beam"]
        self.assertEqual(sum(op["length"] * 2 for op in beam_ops), 512)
        line_ops = [op for batch in manifest["batches"] for op in batch["ops"] if op["op"] == "place"]
        self.assertEqual(len(line_ops), 601)

    def test_batch_preview_is_dry_run(self):
        plan = self.plan.with_name("分批.json")
        self.write(plan, {"ops": [{"op": "fill", "from": [0, 0, 0], "to": [8, 8, 8],
                                   "block": "minecraft:stone"}]})
        calls = []

        def preview(folder, expected, body):
            calls.append(body["action"])
            return {"ok": True, "planned": sum(agent.op_cells(op) for op in body["ops"]),
                    "placed": 0, "missing": {}, "session": self.sid}

        with mock.patch.object(agent, "submit", preview):
            args = agent.parse_args([str(self.world), "batch", str(plan), "--session", self.sid])
            result = agent.run(args)
        self.assertTrue(result["ok"])
        self.assertTrue(result["dryRun"])
        self.assertTrue(calls)
        self.assertEqual(set(calls), {"preview"})
        self.assertFalse(plan.with_name("分批.batch-state.json").exists())

    def test_no_permission(self):
        self.session(canBuild=False)
        for args in (("undo",), ("build", self.plan), ("slope", "--build")):
            self.assertEqual(self.cli(*args, code=2)["error"], "read_only")
        self.exchange("preview", self.plan)
        self.exchange("slope")
        self.exchange("inspect")

    def test_plan_fields_and_utf8_size(self):
        for invalid in ('{"ops":[]}', '{"ops":[],"ops":[{"op":"place"}]}', '{"ops":[1]}',
                        '{"action":"build","ops":[{"op":"place"}]}', '{"ops":[{"op":"place","n":NaN}]}'):
            self.plan.write_text(invalid, encoding="utf-8")
            self.cli("preview", self.plan, code=2)
        self.write(self.plan, {"ops": [{"op": "place", "block": "汉" * 22000}]})
        self.assertEqual(self.cli("build", self.plan, code=2)["error"], "plan")
        self.assertFalse(self.request.exists())

    def test_request_size_boundary(self):
        data = {"x": "z" * (65536 - len(b'{"x":""}'))}
        agent.publish(self.request, data)
        self.assertEqual(self.request.stat().st_size, 65536)
        self.request.unlink()
        data["x"] += "z"
        with self.assertRaises(agent.AgentError) as err:
            agent.publish(self.request, data)
        self.assertEqual(err.exception.output["error"], "too_large")
        self.assertFalse(self.request.exists())

    def test_preserve_pending_even_expired(self):
        self.write(self.request, dict(expiresAt=1, id="previous"))
        old = self.request.read_bytes()
        self.assertTrue(self.cli("status")["pending"])
        self.assertEqual(self.cli("undo", code=2)["error"], "pending")
        self.assertEqual(self.request.read_bytes(), old)

    def test_atomic_publish_loses_race(self):
        self.request.write_bytes(b"keep me")
        with self.assertRaises(agent.AgentError) as err:
            agent.publish(self.request, {"action": "undo"})
        self.assertEqual(err.exception.output["error"], "pending")
        self.assertEqual(self.request.read_bytes(), b"keep me")
        self.assertEqual(sorted(p.name for p in self.folder.iterdir()), ["request.json", "session.json"])

    def test_lock_survives_request_consumption(self):
        def game(_):
            request = agent.read_json(self.request)
            self.request.unlink()
            child = subprocess.run([sys.executable, "-B", agent.__file__, self.world, "undo"],
                                   capture_output=True, encoding="utf-8", timeout=5)
            self.assertEqual(child.returncode, 2, child)
            self.assertEqual(json.loads(child.stdout)["error"], "busy")
            self.assertFalse(self.request.exists())
            self.write(self.result, dict(session=self.sid, id=request["id"], ok=True))

        with mock.patch.object(agent.time, "sleep", side_effect=game):
            self.cli("build", self.plan)
        self.exchange("undo")

    def test_wait_for_matching_result(self):
        stages = iter(("wrong_id", "wrong_session", "invalid_ok", "match"))
        self.result.write_bytes(b"{")

        def game(_):
            stage = next(stages)
            request = agent.read_json(self.request)
            self.write(self.result, dict(session="old" if stage == "wrong_session" else self.sid,
                                         id="old" if stage == "wrong_id" else request["id"],
                                         ok=1 if stage == "invalid_ok" else True, stage=stage))

        with mock.patch.object(agent.time, "sleep", side_effect=game):
            self.assertEqual(self.cli("inspect")["stage"], "match")

    def test_bootstrap_ignores_old_id_and_non_boolean_ok(self):
        request = dict(id=str(uuid.uuid4()))
        result = self.folder / "anchor-result.json"
        self.write(result, dict(id="old", ok=True))
        success = dict(id=request["id"], ok=True, placed=2)
        replies = iter((dict(id=request["id"], ok=1), dict(id=request["id"], ok="false"), success))
        with mock.patch.object(agent.time, "sleep", side_effect=lambda _: self.write(result, next(replies))):
            self.assertEqual(agent.await_bootstrap_result(self.folder, request), success)

    def test_bootstrap_returns_cancellation_and_expiry(self):
        for error, elapsed in (("Teleport cancelled", 1), ("Teleport confirmation expired", 201)):
            with self.subTest(error=error):
                request = dict(id=str(uuid.uuid4()))
                failure = dict(id=request["id"], ok=False, error=error)
                self.write(self.folder / "anchor-result.json", failure)
                with mock.patch.object(agent.time, "monotonic", side_effect=[0, elapsed]):
                    self.assertEqual(agent.await_bootstrap_result(self.folder, request), failure)

    def test_bootstrap_timeout_preserves_request_id(self):
        self.write(self.folder / "anchor-offer.json", dict(protocol=1, active=True, dimension=-1,
                   nonce=str(uuid.uuid4()), expiresAt=agent.now_ms() + 30_000))
        with mock.patch.object(agent.time, "monotonic", side_effect=[0, 205]):
            reply = self.cli("anchors", "--a", 0, 64, 0, "--b", 5, 64, 5, code=2)
        self.assertEqual(reply["error"], "timeout")
        self.assertEqual(reply["id"], agent.read_json(self.folder / "anchor-request.json")["id"])
        self.assertIn("勿盲目重试", reply["message"])

    def test_timeout_keeps_request_and_id(self):
        with mock.patch.object(agent, "WAIT_SECONDS", 0):
            reply = self.cli("undo", code=2)
        self.assertEqual(reply["error"], "timeout")
        self.assertIn("勿盲目重试", reply["message"])
        self.assertEqual(reply["session"], self.sid)
        self.assertEqual(reply["id"], agent.read_json(self.request)["id"])
        self.assertEqual(self.cli("undo", code=2)["error"], "pending")


if __name__ == "__main__":
    unittest.main()
