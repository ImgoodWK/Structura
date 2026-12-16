"""Check the remapped development package, localized resources and bundled client against the source tree."""
import hashlib
import json
from pathlib import Path
import re
import struct
from zipfile import ZipFile

tools = Path(__file__).resolve().parent
proj = tools.parents[1]
version = re.search(r"(?m)^modVersion\s*=\s*(\S+)", (proj / "gradle.properties").read_text(encoding="utf-8"))[1]
main = proj / "src/main"
jar = proj / "build/libs" / f"structura-{version}.jar"
assets = "assets/structura/"
keys = set("tip1 tip2 tip3 point box local needA write cost read off error built undone retry".split())

with ZipFile(jar) as archive:
    assert archive.testzip() is None
    assert json.loads(archive.read("mcmod.info"))[0]["version"] == version
    assert version.encode() in archive.read("structura/Structura.class")
    assert b"func_149727_a" in archive.read("structura/agent/AnchorBlock.class")
    assert b"onBlockActivated" not in archive.read("structura/agent/AnchorBlock.class")
    assert b"func_147465_d" in archive.read("structura/agent/Construction.class")
    for path in (main / "java/structura/agent").glob("*.java"):
        assert archive.read(f"structura/agent/{path.stem}.class")
    assert archive.read("structura/compat/ArchSlope.class")
    assert "structura/debug/ArchSlope.class" not in archive.namelist()
    assert not any(n.startswith(("gcewing/architecture/", "com/cricketcraft/chisel/")) for n in archive.namelist())
    print("PASS remapped main classes, version", version, "and optional dependency isolation")

    for suffix in ("", "_n", "_s"):
        path = assets + "textures/blocks/agent_anchor" + suffix + ".png"
        raw = archive.read(path)
        assert raw == (main / "resources" / path).read_bytes()
        assert raw[:8] == b"\x89PNG\r\n\x1a\n" and struct.unpack(">IIBB", raw[16:26]) == (64,64,8,6)
    print("PASS three 64x64 RGBA textures")
    translations = []
    for lang in ("zh_CN", "en_US"):
        lines = archive.read(assets + "lang/" + lang + ".lang").decode("utf-8").splitlines()
        assert sum(line.startswith("tile.structura.agent_anchor.name=") for line in lines) == 1
        data = [line.split("=",1) for line in lines if line.startswith("structura.anchor.")]
        assert len(data) == len(keys) and {key.split(".")[-1] for key,_ in data} == keys
        translations.append({k:v.count("%s") for k,v in data})
        path = assets + "manual/" + lang + "/agent_anchor.txt"
        assert archive.read(path) == (main / "resources" / path).read_bytes()
        page = archive.read(path).decode("utf-8")
        assert all(term in page for term in ("@agent_anchor|","ArchitectureCraft","512","F3+P","structura-agent"))
    assert translations[0] == translations[1]
    print("PASS English and Chinese names, messages, format placeholders and manual pages")
    for name in ("README.md","agent.py","beam.json","pavilion.json"):
        assert archive.read(assets + "agent/" + name) == (tools / name).read_bytes()
    print("PASS embedded local client, protocol, beam and pavilion plans")
print("SHA256",hashlib.sha256(jar.read_bytes()).hexdigest(),jar.name)
