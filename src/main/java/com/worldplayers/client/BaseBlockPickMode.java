package com.worldplayers.client;

import com.worldplayers.WorldPlayers;
import com.worldplayers.network.BaseRegisterPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端：「选方块」状态 —— 登记独立工作方块（基地阶段 1，0.3.4alpha4）。
 *
 * <p>从手册「基地仓储 → 独立工作方块 → 登记工作方块」进入：手册关掉、屏幕上一行提示；
 * **右键**准心指着的方块 → 把坐标发给服务端登记；**左键**取消。和区域规划同一套射线手势。</p>
 */
@EventBusSubscriber(modid = WorldPlayers.MOD_ID, value = Dist.CLIENT)
public final class BaseBlockPickMode {
    private static final int EXIT_MESSAGE_TICKS = 40;

    private static boolean active;
    private static int exitMessageTicks;

    public static boolean active() {
        return active;
    }

    public static void enter() {
        active = true;
        exitMessageTicks = 0;
    }

    public static void exit() {
        if (!active) {
            return;
        }
        active = false;
        exitMessageTicks = EXIT_MESSAGE_TICKS;
    }

    public static void reset() {
        active = false;
        exitMessageTicks = 0;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (exitMessageTicks > 0) {
            exitMessageTicks--;
        }
    }

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        if (!active || event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null) {
            return;
        }
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            exit();
            event.setCanceled(true);
            return;
        }
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            return;
        }
        if (minecraft.hitResult instanceof BlockHitResult hit) {
            PacketDistributor.sendToServer(
                new BaseRegisterPayload(BaseRegisterPayload.REGISTER, hit.getBlockPos()));
            exit();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) {
            return;
        }
        if (!active && exitMessageTicks <= 0) {
            return;
        }
        GuiGraphics gui = event.getGuiGraphics();
        Component text = Component.translatable(active
            ? "chat.worldplayers.base.pick_mode_on"
            : "chat.worldplayers.base.pick_mode_off");
        int alpha = active ? 255 : (int) (255.0F * Math.min(1.0F, exitMessageTicks / 20.0F));
        int color = (Math.max(0, Math.min(255, alpha)) << 24) | 0xFFFFFF;
        int x = (gui.guiWidth() - minecraft.font.width(text)) / 2;
        int y = gui.guiHeight() - 58;
        gui.drawString(minecraft.font, text, x, y, color, true);
    }

    private BaseBlockPickMode() {
    }
}
