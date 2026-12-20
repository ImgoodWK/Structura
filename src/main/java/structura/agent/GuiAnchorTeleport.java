package structura.agent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.StatCollector;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** Client tick only. Never replace a container, book, chat screen or pause menu. */
public final class GuiAnchorTeleport extends GuiScreen {
    public static final class Opener {
        private final AgentBridge bridge;
        public Opener(AgentBridge bridge) { this.bridge = bridge; }

        @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            TeleportPrompt next = bridge.prompt();
            if (next == null || !next.waiting(System.currentTimeMillis())) return;
            Minecraft client = Minecraft.getMinecraft();
            if (client.currentScreen == null && client.inGameHasFocus && valid(client, next)
                    && !Mouse.isButtonDown(0) && !Mouse.isButtonDown(1)) {
                client.displayGuiScreen(new GuiAnchorTeleport(bridge, next));
            }
        }
    }

    private static boolean valid(Minecraft client, TeleportPrompt prompt) {
        return client.isIntegratedServerRunning() && client.theWorld != null && client.thePlayer != null
                && client.thePlayer.isEntityAlive() && client.thePlayer.dimension == prompt.dimension;
    }

    private static final int W = 296, H = 184;
    private static final int TEXT = 0xFFE6F0EF, DIM = 0xFFB0C4C5, ACCENT = 0xFF9DE7D4;
    private final AgentBridge bridge;
    private final TeleportPrompt prompt;
    private final long openedAt = System.currentTimeMillis();
    private int left, top;
    private GuiButton confirm;

    private GuiAnchorTeleport(AgentBridge bridge, TeleportPrompt prompt) {
        this.bridge = bridge;
        this.prompt = prompt;
    }

    private static String label(String name, Object... args) {
        return StatCollector.translateToLocalFormatted("structura.anchor.dialog." + name, args);
    }

    @Override public void initGui() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        buttonList.clear();
        buttonList.add(new GuiButton(0, left + 12, top + H - 32, 118, 20, label("cancel")));
        confirm = new GuiButton(1, left + 138, top + H - 32, 146, 20, label("accept"));
        confirm.enabled = false;
        buttonList.add(confirm);
    }

    @Override public boolean doesGuiPauseGame() { return false; }

    @Override public void updateScreen() {
        long now = System.currentTimeMillis();
        if (bridge.prompt() != prompt || !prompt.waiting(now) || !valid(mc, prompt)) {
            if (mc.currentScreen == this) mc.displayGuiScreen(null);
            return;
        }
        confirm.enabled = now - openedAt >= 350;
    }

    @Override protected void actionPerformed(GuiButton button) {
        if (button == confirm && confirm.enabled && bridge.prompt() == prompt && valid(mc, prompt)) {
            prompt.answer(true, System.currentTimeMillis());
        }
        mc.displayGuiScreen(null);
    }

    @Override protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(null);
    }

    @Override public void onGuiClosed() {
        // Esc, cancel and other screens dismiss the invitation. A prior answer wins.
        prompt.answer(false, System.currentTimeMillis());
    }

    private void line(String text, int y, int color) {
        fontRendererObj.drawString(text, left + 14, top + y, color);
    }

    @Override public void drawScreen(int mx, int my, float partial) {
        drawDefaultBackground();
        drawRect(left-1, top-1, left+W+1, top+H+1, 0xFF486064);
        drawRect(left, top, left+W, top+H, 0xFC14181C);
        drawRect(left, top, left+W, top+2, ACCENT);
        line("STRUCTURA  /  " + label("title"), 12, ACCENT);
        long seconds = Math.max(0L, (prompt.expiresAt - System.currentTimeMillis() + 999L) / 1000L);
        String timer = (seconds / 60) + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
        fontRendererObj.drawString(timer, left + W - 14 - fontRendererObj.getStringWidth(timer),
                top + 12, seconds <= 15 ? 0xFFFFBB78 : DIM);
        line(label("reason"), 32, TEXT);
        drawRect(left+12, top+48, left+W-12, top+95, 0xFF233035);
        fontRendererObj.drawString("A", left+21, top+57, ACCENT);
        fontRendererObj.drawString("B", left+21, top+76, ACCENT);
        fontRendererObj.drawString(prompt.a.toString(), left+39, top+57, TEXT);
        fontRendererObj.drawString(prompt.b.toString(), left+39, top+76, TEXT);
        line(label("target", prompt.dimension, prompt.x, prompt.z), 104, TEXT);
        fontRendererObj.drawSplitString(label("effect"), left+14, top+120, W-28, DIM);
        super.drawScreen(mx, my, partial);
    }
}
