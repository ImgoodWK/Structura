package structura.agent;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import structura.Structura;

/** The block persists in the save. Only an explicit empty-hand click opens a live session. */
public final class AnchorBlock extends Block {
    private final AgentBridge bridge;

    public AnchorBlock(AgentBridge bridge) {
        super(Material.iron);
        this.bridge = bridge;
        setBlockName("structura.agent_anchor");
        setBlockTextureName("structura:agent_anchor");
        setCreativeTab(Structura.TAB);
        setHardness(1.5F);
        setResistance(6);
        setStepSound(soundTypeMetal);
        setLightLevel(0.55F);
    }

    @Override public int getMobilityFlag() { return 2; }

    @Override public boolean onBlockActivated(World w, int x, int y, int z, EntityPlayer p,
            int side, float hitX, float hitY, float hitZ) {
        if (p.getHeldItem() != null) return false;
        if (!w.isRemote && p instanceof EntityPlayerMP)
            bridge.select((EntityPlayerMP)p, new Plot.Pos(x, y, z));
        return true;
    }

    @Override public void breakBlock(World w, int x, int y, int z, Block old, int meta) {
        if (!w.isRemote) bridge.removed(w, new Plot.Pos(x, y, z));
        super.breakBlock(w, x, y, z, old, meta);
    }

    public static final class Item extends ItemBlock {
        public Item(Block block) { super(block); }

        @Override @SuppressWarnings({"unchecked", "rawtypes"})
        public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
            for (int i = 1; i <= 3; i++)
                lines.add((i == 1 ? EnumChatFormatting.AQUA : EnumChatFormatting.GRAY)
                        + StatCollector.translateToLocal("structura.anchor.tip" + i));
        }
    }
}
