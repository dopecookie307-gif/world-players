package com.worldplayers.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.worldplayers.WorldPlayers;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

/**
 * 按钮四态演示屏的快捷键（R1，2026-12-11）。
 *
 * <p>单独一个类，避免碰 {@code WorldPlayersClient} 这个老文件（零改动原则）。</p>
 */
@EventBusSubscriber(modid = WorldPlayers.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class WpButtonGalleryKeys {
    /** F9：打开 / 关闭四态演示屏（原版 F9 未占用）。 */
    static final KeyMapping OPEN_GALLERY = new KeyMapping(
        "key.worldplayers.button_gallery",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_F9,
        "key.categories.worldplayers");

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(OPEN_GALLERY);
    }

    private WpButtonGalleryKeys() {
    }
}
