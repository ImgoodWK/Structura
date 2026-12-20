package structura.agent;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;

/** Explicit player confirmation for the one-shot coordinate bootstrap teleport. */
public final class CommandAgentAccept extends CommandBase {
    private final AgentBridge bridge;
    public CommandAgentAccept(AgentBridge bridge) { this.bridge = bridge; }
    @Override public String getCommandName() { return "structura_agent_accept"; }
    @Override public String getCommandUsage(ICommandSender sender) { return "/structura_agent_accept <invite>"; }
    @Override public int getRequiredPermissionLevel() { return 0; }
    @Override public void processCommand(ICommandSender sender, String[] args) {
        if (!(sender instanceof EntityPlayerMP) || args.length != 1) throw new WrongUsageException(getCommandUsage(sender));
        bridge.acceptTeleport((EntityPlayerMP)sender, args[0]);
    }
}
