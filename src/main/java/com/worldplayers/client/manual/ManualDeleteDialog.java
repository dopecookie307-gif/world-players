package com.worldplayers.client.manual;

import com.worldplayers.resident.WorkZone;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import static com.worldplayers.client.manual.ManualLayout.*;

/**
 * 手册的删除确认小窗（区域清单尾的 ✕）：确认发删除包，取消关窗。
 *
 * <p>弹窗期间其它点击都吞掉；绘制内容与 0.3.3alpha7 一致。</p>
 */
final class ManualDeleteDialog {
    private final ManualScreen host;
    private final ManualZonePage page;

    ManualDeleteDialog(ManualScreen host, ManualZonePage page) {
        this.host = host;
        this.page = page;
    }

    /** 删除确认窗的点击。返回 true = 已处理（弹窗期间所有点击都吞掉）。 */
    boolean click(float pageX, float pageY) {
        WorkZone zone = this.page.pendingDelete();
        if (zone == null) {
            return true;
        }
        int w = 200;
        int h = 74;
        int x = (host.theme.pageWidth() - w) / 2;
        int y = (host.theme.pageHeight() - h) / 2;
        int bw = 84;
        int by = y + h - 28;
        if (ManualUi.inside(pageX, pageY, x + 8, by, bw, 20)) {
            com.worldplayers.client.ZoneUi.click();
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new com.worldplayers.network.ZoneDeletePayload(zone.name(), zone.origin()));
            this.page.clearPendingDelete();
            return true;
        }
        if (ManualUi.inside(pageX, pageY, x + w - 8 - bw, by, bw, 20)) {
            com.worldplayers.client.ZoneUi.click();
            this.page.clearPendingDelete();
            return true;
        }
        return true;
    }

    /** 删除确认窗：是否要删除工作区域 名称（类型）？确认 / 取消。 */
    void render(GuiGraphics guiGraphics, WorkZone zone, float pageX, float pageY) {
        if (zone == null) {
            return;
        }
        guiGraphics.fill(0, 0, host.theme.pageWidth(), host.theme.pageHeight(), 0x88000000);
        int w = 200;
        int h = 74;
        int x = (host.theme.pageWidth() - w) / 2;
        int y = (host.theme.pageHeight() - h) / 2;
        guiGraphics.fill(x, y, x + w, y + h, 0xF0201A0E);
        guiGraphics.fill(x, y, x + w, y + 1, 0xFF808080);
        guiGraphics.fill(x, y + h - 1, x + w, y + h, 0xFF808080);
        Component line = Component.translatable("gui.worldplayers.manual.zone_delete_confirm",
            zone.name(), Component.translatable(ManualUi.zoneTypeKey(zone.type())));
        guiGraphics.drawString(host.font(), line, x + (w - host.font().width(line)) / 2, y + 14,
            0xFFFFFF, true);
        // 确认 / 取消 两个原版按钮
        int bw = 84;
        int by = y + h - 28;
        boolean confirmHover = ManualUi.inside(pageX, pageY, x + 8, by, bw, 20);
        boolean cancelHover = ManualUi.inside(pageX, pageY, x + w - 8 - bw, by, bw, 20);
        host.ui.drawVanillaButton(guiGraphics, x + 8, by, bw, 20,
            Component.translatable("gui.worldplayers.manual.zone_delete_yes"), confirmHover);
        host.ui.drawVanillaButton(guiGraphics, x + w - 8 - bw, by, bw, 20,
            Component.translatable("gui.worldplayers.manual.zone_delete_no"), cancelHover);
    }
}
