package com.worldplayers.client;

import com.worldplayers.WorldPlayers;
import com.worldplayers.ui.debug.WpButtonGalleryScreen;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 打开按钮四态演示屏（R1，2026-12-11）。
 *
 * <p>只在没有其它界面时打开；演示屏开着时按键会被吞掉，不会反复开关。</p>
 */
@EventBusSubscriber(modid = WorldPlayers.MOD_ID, value = Dist.CLIENT)
public final class WpButtonGalleryClient {
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        while (WpButtonGalleryKeys.OPEN_GALLERY.consumeClick()) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.screen == null) {
                minecraft.setScreen(new WpButtonGalleryScreen());
            }
        }
    }

    private WpButtonGalleryClient() {
    }
}
