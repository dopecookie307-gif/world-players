package com.worldplayers.client.manual;

import com.worldplayers.client.ClientSkins;
import com.worldplayers.config.WPClientConfig;
import com.worldplayers.client.WorkZoneDetailScreen;
import com.worldplayers.client.ZoneStore;
import com.worldplayers.client.ResidentStore;
import com.worldplayers.network.ResidentListPayload;
import com.worldplayers.ui.widget.WpPaintedButton;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

import static com.worldplayers.client.manual.ManualLayout.*;

/**
 * 手册「成员列表」页：招募按钮 + 居民行（头像 / 工作 / 床）+ 排序 + 滚动。
 *
 * <p>从 0.3.3alpha7 的 {@code ManualScreen} 原样拆出，绘制与命中口径不变。</p>
 */
public final class ManualMemberPage {
    private final ManualScreen host;

    /** 是否在编辑居民顺序（羽毛变绿 ✓）。 */
    private boolean editMode;
    /** 编辑期间的本地顺序副本（不保存就丢弃）。 */
    private List<ResidentListPayload.Member> editList;
    private int dragIndex = -1;
    private int hoverIndex = -1;
    /** 成员列表滚动了多少行（人多时可以翻）。 */
    private int scroll;
    /** 正在拖拽成员列表滚动条。 */
    private boolean scrollDragging;

    ManualMemberPage(ManualScreen host) {
        this.host = host;
    }

    private ManualUi ui() {
        return host.ui;
    }

    /** 只清行拖拽（保存顺序时用；滚动条状态不动）。 */
    private void clearRowDrag() {
        this.dragIndex = -1;
        this.hoverIndex = -1;
    }

    // ------------------------------------------------------------------
    // 绘制
    // ------------------------------------------------------------------

    /**
     * 成员列表页：顶部「招募新成员」按钮 → 进入绑定床铺模式；
     * 下面是羽毛（编辑居民顺序）+ 一行一个居民：
     * 成员框（当前皮肤头像 + 名字）｜ 工作框（绑定工作区图标 + 名称，未绑定 = 无业）｜ 床框（床 / 流浪）。
     */
    void render(GuiGraphics guiGraphics, float pageX, float pageY) {
        int buttonW = host.theme.pageWidth() - PLAN_MARGIN * 2;
        boolean hovered = ManualUi.inside(pageX, pageY, PLAN_MARGIN, PLAN_BUTTON_TOP,
            buttonW, PLAN_BUTTON_H);
        Component label = Component.translatable("gui.worldplayers.manual.recruit");
        WpPaintedButton.sprite(guiGraphics, host.font(), PLAN_MARGIN, PLAN_BUTTON_TOP,
            buttonW, PLAN_BUTTON_H, label, hovered);

        // 居民顺序羽毛（和区域页同一位置同一观感）
        ui().renderFeather(guiGraphics, pageX, pageY, FEATHER_Y, this.editMode);

        List<ResidentListPayload.Member> members =
            this.editMode && this.editList != null ? this.editList : orderedMembers();
        if (members.isEmpty()) {
            guiGraphics.drawString(host.font(),
                Component.translatable("gui.worldplayers.manual.members_empty"),
                CONTENT_X, MEMBER_LIST_TOP, host.theme.inkMutedColor(), false);
            return;
        }
        int maxRows = Math.max(1, (host.theme.pageHeight() - MEMBER_LIST_TOP - 10) / MEMBER_ROW);
        this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, members.size() - maxRows));
        int rows = Math.min(members.size() - this.scroll, maxRows);
        for (int slot = 0; slot < rows; slot++) {
            int i = this.scroll + slot;
            int y = MEMBER_LIST_TOP + slot * MEMBER_ROW;
            if (this.editMode && this.dragIndex >= 0
                    && (i == this.dragIndex || i == this.hoverIndex)) {
                ui().drawEmptySlot(guiGraphics, CONTENT_X, y, rowWidth(), MEMBER_BOX_H);
                // 源位置显示"被悬浮成员"的半透明影像（和侧边栏编辑一个观感）
                if (i == this.dragIndex && this.hoverIndex >= 0
                        && this.hoverIndex != this.dragIndex
                        && this.hoverIndex < members.size()) {
                    drawRow(guiGraphics, members.get(this.hoverIndex),
                        CONTENT_X, y, -1, -1, 0.45F);
                }
                continue;
            }
            drawRow(guiGraphics, members.get(i), CONTENT_X, y, pageX, pageY, 1.0F);
        }
        if (members.size() > maxRows) {
            renderScrollbar(guiGraphics, members.size(), maxRows);
        }
    }

    /** 拖拽中的成员行跟着鼠标走（画在最上层）。 */
    void renderDragGhost(GuiGraphics guiGraphics, float pageX, float pageY) {
        if (this.dragIndex < 0 || this.editList == null || this.dragIndex >= this.editList.size()) {
            return;
        }
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0.0F, 0.0F, 400.0F);
        int x = Math.round(pageX - rowWidth() / 2.0F);
        int y = Math.round(pageY - MEMBER_BOX_H / 2.0F);
        drawRow(guiGraphics, this.editList.get(this.dragIndex), x, y, -1, -1, 0.85F);
        guiGraphics.pose().popPose();
    }

    /** 成员框的悬浮提示（居民当前坐标）：用屏幕坐标画在鼠标旁边。 */
    void renderTooltip(GuiGraphics gui, int mouseX, int mouseY, float pageX, float pageY) {
        if (this.editMode || this.dragIndex >= 0 || host.sidebar.dragActive()) {
            return;
        }
        int index = indexAt(pageX, pageY);
        if (index < 0) {
            return;
        }
        List<ResidentListPayload.Member> members = orderedMembers();
        if (index >= members.size()) {
            return;
        }
        int slotY = MEMBER_LIST_TOP + (index - this.scroll) * MEMBER_ROW;
        int[] box = layout(slotY);
        if (!ManualUi.inside(pageX, pageY, box[0], slotY, box[1], MEMBER_BOX_H)) {
            return;
        }
        ResidentListPayload.Member member = members.get(index);
        gui.renderTooltip(host.font(),
            Component.translatable("gui.worldplayers.manual.member_pos",
                member.posX(), member.posY(), member.posZ()),
            mouseX, mouseY);
    }

    /** 画一个成员行（alpha &lt; 1 时是拖拽影像）。 */
    private void drawRow(GuiGraphics gui, ResidentListPayload.Member member,
                         int rowX, int y, float pageX, float pageY, float alpha) {
        int memberX = rowX;
        int total = rowWidth();
        int[] widths = widths(total);
        int memberW = widths[0];
        int jobW = widths[1];
        int bedW = widths[2];
        int jobX = memberX + memberW + MEMBER_GAP;
        int bedX = jobX + jobW + MEMBER_GAP;
        boolean interactive = alpha >= 1.0F && !this.editMode;

        // ---- 成员框：当前皮肤头像 + 名字 ----
        boolean memberHover = interactive && ManualUi.inside(pageX, pageY, memberX, y, memberW, MEMBER_BOX_H);
        if (memberHover) {
            WpPaintedButton.rowHover(gui, memberX, y, memberW, MEMBER_BOX_H);
        }
        drawHead(gui, member, memberX + 1, y + 1, alpha);
        Component name = member.name() == null || member.name().isBlank()
            ? Component.translatable("entity.worldplayers.resident")
            : Component.literal(member.name());
        if (!member.hasBed()) {
            name = Component.translatable("gui.worldplayers.name_wanderer_suffix", name);
        }
        ui().drawMarquee(gui, name.getString(), memberX + 19, y + 5, memberW - 21,
            memberHover, host.theme.inkColor(), 1.0F, true);

        // ---- 工作框：绑定的工作区域；没有 = 无业 ----
        com.worldplayers.resident.WorkZone job = jobZoneOf(member);
        boolean jobHover = interactive && job != null && ManualUi.inside(pageX, pageY, jobX, y, jobW, MEMBER_BOX_H);
        if (jobHover) {
            WpPaintedButton.rowHover(gui, jobX, y, jobW, MEMBER_BOX_H);
        }
        if (job == null) {
            Component none = Component.translatable("gui.worldplayers.manual.member_job_none");
            gui.drawString(host.font(), none, jobX + (jobW - host.font().width(none)) / 2, y + 5,
                host.theme.inkMutedColor(), false);
        } else {
            gui.renderItem(ManualUi.zoneIcon(job.type()), jobX + 1, y + 1);
            ui().drawMarquee(gui, job.name(), jobX + 19, y + 5, jobW - 21,
                jobHover, host.theme.inkColor(), 1.0F, true);
        }

        // ---- 床框：床图标 + 床坐标（悬浮可滚动查看）；没有床 = 流浪 ----
        if (member.hasBed()) {
            boolean bedHover = interactive && ManualUi.inside(pageX, pageY, bedX, y, bedW, MEMBER_BOX_H);
            if (bedHover) {
                WpPaintedButton.rowHover(gui, bedX, y, bedW, MEMBER_BOX_H);
            }
            gui.renderItem(new ItemStack(Items.RED_BED), bedX + 1, y + 1);
            String coord = member.bed().getX() + ", " + member.bed().getY() + ", " + member.bed().getZ();
            ui().drawMarquee(gui, coord, bedX + 19, y + 6, bedW - 21,
                bedHover, host.theme.inkColor(), 0.75F, true);
        } else {
            Component free = Component.translatable("gui.worldplayers.manual.member_free");
            gui.drawString(host.font(), free, bedX + (bedW - host.font().width(free)) / 2, y + 5,
                host.theme.inkMutedColor(), false);
        }
    }

    /** 成员头像 = 他当前用的皮肤头部（8×8 头部 + 帽子层，16×16 显示）。 */
    private void drawHead(GuiGraphics gui, ResidentListPayload.Member member,
                          int x, int y, float alpha) {
        ResourceLocation texture = ClientSkins.skin(member.skin()).texture();
        if (alpha < 1.0F) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        }
        gui.blit(texture, x, y, 16, 16, 8.0F, 8.0F, 8, 8, 64, 64);
        gui.blit(texture, x, y, 16, 16, 40.0F, 8.0F, 8, 8, 64, 64);
        if (alpha < 1.0F) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    /** 这个居民绑定的工作区域（`WorkZone.resident` 存的是居民 UUID）；没有返回 null。 */
    @javax.annotation.Nullable
    private com.worldplayers.resident.WorkZone jobZoneOf(ResidentListPayload.Member member) {
        String id = member.id().toString();
        for (com.worldplayers.resident.WorkZone zone : ZoneStore.zones()) {
            if (zone.hasEmployee(id)) {
                return zone;
            }
        }
        return null;
    }

    /** 成员列表的显示顺序：按 `WPClientConfig.memberOrder`，没列到的排在后面。 */
    private List<ResidentListPayload.Member> orderedMembers() {
        List<ResidentListPayload.Member> all = new ArrayList<>(ResidentStore.members());
        List<ResidentListPayload.Member> out = new ArrayList<>();
        for (String id : WPClientConfig.memberOrderList()) {
            for (var member : all) {
                if (member.id().toString().equals(id) && !out.contains(member)) {
                    out.add(member);
                }
            }
        }
        for (var member : all) {
            if (!out.contains(member)) {
                out.add(member);
            }
        }
        return out;
    }

    private List<ResidentListPayload.Member> listForScroll() {
        return this.editMode && this.editList != null ? this.editList : orderedMembers();
    }

    /** 成员列表可见行数。 */
    private int visibleRows() {
        return Math.max(1, (host.theme.pageHeight() - MEMBER_LIST_TOP - 10) / MEMBER_ROW);
    }

    boolean dragActive() {
        return this.dragIndex >= 0;
    }

    /** 成员页羽毛 / 招募按钮的悬浮提示（屏幕坐标）。返回 true = 已画。 */
    boolean buttonTooltip(GuiGraphics gui, int mouseX, int mouseY, float pageX, float pageY) {
        if (host.currentTab != TAB_MEMBERS) {
            return false;
        }
        // 成员列表页的羽毛：编辑 / 保存居民顺序
        if (ManualUi.inside(pageX, pageY, FEATHER_X, FEATHER_Y, FEATHER_SIZE, FEATHER_SIZE)) {
            gui.renderTooltip(host.font(), Component.translatable(this.editMode
                ? "gui.worldplayers.manual.member_save_hint"
                : "gui.worldplayers.manual.member_edit_hint"), mouseX, mouseY);
            return true;
        }
        // 「招募新成员」按钮：提示要消耗多少食物（数量跟服务端配置浮动）
        int recruitW = host.theme.pageWidth() - PLAN_MARGIN * 2;
        if (ManualUi.inside(pageX, pageY, PLAN_MARGIN, PLAN_BUTTON_TOP, recruitW, PLAN_BUTTON_H)) {
            gui.renderTooltip(host.font(), Component.translatable(
                "gui.worldplayers.manual.recruit_hint", ResidentStore.recruitCost()), mouseX, mouseY);
            return true;
        }
        return false;
    }

    private int rowWidth() {
        return host.theme.pageWidth() - CONTENT_X * 2;
    }

    /** 一行里的三框布局：[成员x, 宽, 工作x, 宽, 床x, 宽, y]。 */
    private int[] layout(int y) {
        int left = CONTENT_X;
        int total = rowWidth();
        int[] widths = widths(total);
        int memberX = left;
        int jobX = memberX + widths[0] + MEMBER_GAP;
        int bedX = jobX + widths[1] + MEMBER_GAP;
        return new int[]{memberX, widths[0], jobX, widths[1], bedX, widths[2], y};
    }

    /** 成员框 36%、工作框 28%、剩下给床框。 */
    private int[] widths(int total) {
        int memberW = Math.round(total * 0.36F);
        int jobW = Math.round(total * 0.28F);
        int bedW = total - memberW - jobW - MEMBER_GAP * 2;
        return new int[]{memberW, jobW, bedW};
    }

    private void renderScrollbar(GuiGraphics gui, int total, int visible) {
        int x = host.theme.pageWidth() - ZONE_SCROLL_GAP - ZONE_SCROLL_W;
        int top = MEMBER_LIST_TOP;
        int height = visible * MEMBER_ROW;
        int maxScroll = Math.max(1, total - visible);
        int thumb = Math.max(12, height * visible / total);
        int thumbY = top + (height - thumb) * this.scroll / maxScroll;
        gui.fill(x, top, x + ZONE_SCROLL_W, top + height, 0x33000000);
        gui.fill(x, thumbY, x + ZONE_SCROLL_W, thumbY + thumb, 0x99000000);
    }

    /** 鼠标所在的成员行（页面坐标）；不在任何行返回 -1。 */
    private int indexAt(float pageX, float pageY) {
        int count = this.editMode && this.editList != null
            ? this.editList.size() : orderedMembers().size();
        int rows = Math.min(count - this.scroll, visibleRows());
        for (int slot = 0; slot < rows; slot++) {
            int y = MEMBER_LIST_TOP + slot * MEMBER_ROW;
            if (ManualUi.inside(pageX, pageY, CONTENT_X, y, rowWidth(), MEMBER_BOX_H)) {
                return this.scroll + slot;
            }
        }
        return -1;
    }

    /** 点到成员列表滚动条了吗。 */
    private boolean scrollbarAt(float pageX, float pageY) {
        List<ResidentListPayload.Member> members = listForScroll();
        int visible = visibleRows();
        if (members.size() <= visible) {
            return false;
        }
        int x = host.theme.pageWidth() - ZONE_SCROLL_GAP - ZONE_SCROLL_W;
        return ManualUi.inside(pageX, pageY, x - 2, MEMBER_LIST_TOP, ZONE_SCROLL_W + 4,
            visible * MEMBER_ROW);
    }

    /** 拖拽 / 点击滚动条 → 按比例更新 scroll。 */
    private void updateScrollFromMouse(float pageY) {
        List<ResidentListPayload.Member> members = listForScroll();
        int visible = visibleRows();
        int max = Math.max(0, members.size() - visible);
        if (max <= 0) {
            this.scroll = 0;
            return;
        }
        int top = MEMBER_LIST_TOP;
        int height = visible * MEMBER_ROW;
        int thumb = Math.max(12, height * visible / members.size());
        float ratio = (pageY - top - thumb / 2.0F) / Math.max(1, height - thumb);
        this.scroll = Mth.clamp(Math.round(ratio * max), 0, max);
    }

    /** 保存居民顺序（羽毛 ✓）。 */
    private void saveOrder() {
        if (this.editList == null) {
            return;
        }
        List<String> ids = new ArrayList<>();
        for (var member : this.editList) {
            ids.add(member.id().toString());
        }
        // 合并：这次没出现在列表里的成员保持在后面
        List<String> order = new ArrayList<>(WPClientConfig.memberOrderList());
        order.removeAll(ids);
        order.addAll(ids);
        WPClientConfig.setMemberOrder(order);
        WPClientConfig.save();
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    /** 羽毛 / 招募按钮 / 成员框 / 工作框。返回 true = 已处理。 */
    boolean handleClick(float pageX, float pageY) {
        // 羽毛 → 编辑 / 保存居民顺序
        if (ManualUi.inside(pageX, pageY, FEATHER_X, FEATHER_Y, FEATHER_SIZE, FEATHER_SIZE)) {
            host.playButtonClick();
            if (this.editMode) {
                saveOrder();
                this.editMode = false;
                this.editList = null;
                clearRowDrag();
            } else {
                this.editList = new ArrayList<>(orderedMembers());
                this.editMode = true;
                clearRowDrag();
            }
            return true;
        }
        if (this.editMode) {
            int index = indexAt(pageX, pageY);
            if (index >= 0) {
                this.dragIndex = index;
                this.hoverIndex = index;
            }
            return true;
        }
        int buttonW = host.theme.pageWidth() - PLAN_MARGIN * 2;
        if (ManualUi.inside(pageX, pageY, PLAN_MARGIN, PLAN_BUTTON_TOP, buttonW, PLAN_BUTTON_H)) {
            host.playButtonClick();
            com.worldplayers.client.BedBindMode.enterRecruit();
            host.onClose();
            return true;
        }
        // 滚动条：按住拖动
        if (scrollbarAt(pageX, pageY)) {
            this.scrollDragging = true;
            updateScrollFromMouse(pageY);
            return true;
        }
        int index = indexAt(pageX, pageY);
        if (index >= 0) {
            List<ResidentListPayload.Member> members = orderedMembers();
            ResidentListPayload.Member member = members.get(index);
            // 点击命中必须用「屏幕上的行号」= 绝对索引 - 滚动量
            int y = MEMBER_LIST_TOP + (index - this.scroll) * MEMBER_ROW;
            int[] box = layout(y);
            // 成员框 → 只读的居民界面（不显示玩家背包、不可编辑、不冻结 AI）
            if (ManualUi.inside(pageX, pageY, box[0], y, box[1], MEMBER_BOX_H)) {
                host.playButtonClick();
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                    new com.worldplayers.network.OpenResidentViewPayload(member.id()));
                host.onClose();
                return true;
            }
            // 工作框 → 工作区域详情页
            if (ManualUi.inside(pageX, pageY, box[2], y, box[3], MEMBER_BOX_H)) {
                com.worldplayers.resident.WorkZone zone = jobZoneOf(member);
                if (zone != null) {
                    host.playButtonClick();
                    host.minecraft().setScreen(new WorkZoneDetailScreen(zone,
                        WorkZoneDetailScreen.FROM_MEMBERS, null));
                }
                return true;
            }
            // 床框：只显示，不可点
            if (ManualUi.inside(pageX, pageY, box[4], y, box[5], MEMBER_BOX_H)) {
                return true;
            }
            return false;
        }
        return false;
    }

    /** 成员列表的滚轮。返回 true = 已处理。 */
    boolean scroll(float pageX, float pageY, double scrollY) {
        if (scrollY == 0.0D) {
            return false;
        }
        List<ResidentListPayload.Member> members = listForScroll();
        int visible = visibleRows();
        if (ManualUi.inside(pageX, pageY, CONTENT_X - 2, MEMBER_LIST_TOP - 2,
                rowWidth() + 4, visible * MEMBER_ROW + 4)) {
            this.scroll = Mth.clamp(this.scroll - (int) Math.signum(scrollY),
                0, Math.max(0, members.size() - visible));
            return true;
        }
        return false;
    }

    /** 拖动滚动条 / 拖拽行。返回 true = 已处理。 */
    boolean drag(float pageX, float pageY) {
        if (this.scrollDragging) {
            updateScrollFromMouse(pageY);
            return true;
        }
        if (this.dragIndex >= 0) {
            int index = indexAt(pageX, pageY);
            if (index >= 0) {
                this.hoverIndex = index;
            }
            return true;
        }
        return false;
    }

    /** 松手：互换两行。返回 true = 已处理。 */
    boolean release(float pageX, float pageY) {
        if (this.scrollDragging) {
            this.scrollDragging = false;
            return true;
        }
        if (this.dragIndex >= 0) {
            int index = indexAt(pageX, pageY);
            if (index >= 0 && index != this.dragIndex && this.editList != null) {
                java.util.Collections.swap(this.editList, this.dragIndex, index);
                host.playButtonClick();
            }
            clearRowDrag();
            return true;
        }
        return false;
    }
}
