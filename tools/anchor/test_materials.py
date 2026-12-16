"""Run python -B test_materials.py with a JDK on PATH or in JAVA_HOME. No game files needed."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


SOURCE = Path(__file__).resolve().parents[2] / "src/main/java/structura/agent/Materials.java"

STACK = """
package net.minecraft.item;
import java.util.*;

public class ItemStack {
    final String item;
    final int damage;
    public int stackSize;
    public final Map<String,Object> tag;

    public ItemStack(String item, int count, int damage, Map<String,Object> tag) {
        this.item = item;
        this.stackSize = count;
        this.damage = damage;
        this.tag = tag == null ? null : new HashMap<>(tag);
    }
    public String getItem() { return item; }
    public int getMaxStackSize() { return 64; }
    public ItemStack copy() { return new ItemStack(item, stackSize, damage, tag); }
    public static ItemStack copyItemStack(ItemStack s) { return s == null ? null : s.copy(); }
    public boolean isItemEqual(ItemStack s) { return item.equals(s.item) && damage == s.damage; }
    public static boolean areItemStackTagsEqual(ItemStack a, ItemStack b) {
        return Objects.equals(a.tag, b.tag);
    }
    public static boolean areItemStacksEqual(ItemStack a, ItemStack b) {
        return a == b || a != null && b != null && a.stackSize == b.stackSize
                && a.isItemEqual(b) && areItemStackTagsEqual(a,b);
    }
}
"""

INVENTORY = """
package net.minecraft.entity.player;
import net.minecraft.item.ItemStack;

public class InventoryPlayer {
    public final ItemStack[] mainInventory;
    public int writes;
    public InventoryPlayer(ItemStack... slots) { mainInventory = slots; }
    public int getInventoryStackLimit() { return 64; }
    public void markDirty() { writes++; }
}
"""

CHECKS = """
package structura.agent;
import java.util.Map;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.ItemStack;

public class Check {
    static ItemStack stone(int n) { return new ItemStack("stone", n, 0, null); }
    static ItemStack roof(int n) {
        return new ItemStack("shape", n, 0, Map.of("Shape", 0, "BaseName", "minecraft:stone", "BaseData", 0));
    }

    public static void main(String[] args) {
        InventoryPlayer bag = new InventoryPlayer(stone(1));
        Materials tx = new Materials(bag);
        assert tx.reserve(stone(1));
        assert !tx.reserve(stone(1)) : "shortage";
        assert bag.mainInventory[0].stackSize == 1 && bag.writes == 0 : "preview changed inventory";

        ItemStack other = new ItemStack("stone", 8, 1, null);
        bag = new InventoryPlayer(stone(1), other, stone(2));
        tx = new Materials(bag);
        assert tx.reserve(stone(1)) && tx.reserve(stone(1));
        tx.commit();
        assert bag.mainInventory[0] == null && bag.mainInventory[1] == other;
        assert bag.mainInventory[2].stackSize == 1 && bag.writes == 1 : "multi-slot deduction";

        ItemStack named = new ItemStack("stone", 1, 0, Map.of("display", Map.of("Name", "keepsake")));
        ItemStack decorated = roof(1);
        decorated.tag.put("structura_d", 5);
        bag = new InventoryPlayer(named, decorated, roof(1));
        tx = new Materials(bag);
        assert !tx.reserve(stone(1)) : "renamed block";
        assert tx.reserve(roof(1)) && !tx.reserve(roof(1)) : "exact NBT only";
        tx.commit();
        assert bag.mainInventory[0] == named && bag.mainInventory[1] == decorated && bag.mainInventory[2] == null;

        bag = new InventoryPlayer(null, roof(63));
        tx = new Materials(bag);
        ItemStack paid = roof(1);
        tx.refund(paid);
        tx.refund(paid);
        assert bag.mainInventory[0] == null && bag.mainInventory[1].stackSize == 63;
        tx.commit();
        assert bag.mainInventory[1].stackSize == 64 && bag.mainInventory[0] != paid;
        assert ItemStack.areItemStacksEqual(bag.mainInventory[0], paid) : "refund lost NBT";

        bag = new InventoryPlayer(stone(63), named);
        tx = new Materials(bag);
        tx.refund(stone(1));
        try { tx.refund(stone(1)); throw new AssertionError("no space"); }
        catch (IllegalArgumentException expected) {}
        assert bag.mainInventory[0].stackSize == 63 && bag.writes == 0 : "partial refund";

        bag = new InventoryPlayer(stone(1), roof(1));
        tx = new Materials(bag);
        assert tx.reserve(stone(1));
        bag.mainInventory[1].tag.put("BaseData", 1);
        try { tx.commit(); throw new AssertionError("stale inventory"); }
        catch (IllegalStateException expected) {}
        assert bag.mainInventory[0].stackSize == 1 && bag.writes == 0 : "partial commit";
        assert bag.mainInventory[1].tag.get("BaseData").equals(1) : "overwrote external change";
    }
}
"""


class MaterialTests(unittest.TestCase):
    def test_inventory_transactions(self):
        def tool(name):
            return Path(os.environ["JAVA_HOME"]) / "bin" / name if os.getenv("JAVA_HOME") else name

        with tempfile.TemporaryDirectory() as tmp:
            files = {"ItemStack.java": STACK, "InventoryPlayer.java": INVENTORY, "Check.java": CHECKS}
            for name, code in files.items():
                (Path(tmp) / name).write_text(code, encoding="utf-8")
            subprocess.run([tool("javac"), "-J-XX:ActiveProcessorCount=2", "-proc:none", "-encoding", "UTF-8",
                            "-cp", ".", "-d", ".", *files, SOURCE], cwd=tmp, check=True)
            subprocess.run([tool("java"), "-XX:ActiveProcessorCount=2", "-ea", "-cp", ".", "structura.agent.Check"],
                           cwd=tmp, check=True)


if __name__ == "__main__":
    unittest.main()
