package com.worldplayers.ui.hud;

import com.worldplayers.client.BedBindMode;
import com.worldplayers.network.ResidentInteractActionPayload;
import com.worldplayers.network.ResidentInteractActionPayload.Action;
import com.worldplayers.network.ResidentInteractClosePayload;
import com.worldplayers.network.ResidentInteractStatePayload;
import com.worldplayers.ui.widget.WpButton;
import com.worldplayers.ui.widget.WpButtonBar;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 居民互动 HUD（0.4 F1，R3 本体，2026-12-11）。
 *
 * <p>布局（与 MCA Reborn 同款按钮，透明背景、不暂停、鼠标可用）：</p>
 * <pre>
 * 左列（模式组）     右列（互动组）
 *   跟随              聊天
 *   站立              背包
 *   工作              [流浪时] 分配床铺
 *   自由活动
 *   回家休息
 * </pre>
 *
 * <p>四态语义：</p>
 * <ul>
 *   <li><b>已按下 / 当前状态</b>：disabled 贴图 + 亮字（跟随中、站立中、工作阶段、自由阶段、休息中）；</li>
 *   <li><b>不可点</b>：disabled 贴图 + 灰字（无工作区 / 无床）；</li>
 *   <li><b>hover</b>：原版高亮；倒计时 / 原因走 hover 提示。</li>
 * </ul>
 *
 * <p>左上角只显示居民名与工作地点（不再显示「状态：游荡」与倒计时摘要）。</p>
 */
public final class InteractHudScreen extends Screen {
    private static final int BUTTON_WIDTH = 80;
    private static final int BUTTON_HEIGHT = 20;
    /** 左列距屏幕左边。 */
    private static final int LEFT_MARGIN = 20;
    /** 右列距屏幕右边：贴最右侧（主人 2026-12-11：不要再留 90）。 */
    private static final int RIGHT_MARGIN = 10;
    /** 两列共同的顶边距（右列仍从这里开始，主人 2026-12-11 晚：右列保持原样）。 */
    private static final int TOP_MARGIN = 10;
    /**
     * 左列按钮的起始 y：给左上角「名字 + 工作地点」两行字让位（主人 2026-12-11 晚）。
     * 文字画在 {@code TOP_MARGIN} 与 {@code TOP_MARGIN + 12}，字底约 31，这里留 11px 空隙。
     */
    private static final int LEFT_BUTTON_TOP = 42;
    /** 按钮垂直间距（MCA 行距 21 - 按钮高 20 = 1）。 */
    private static final int SPACING = 1;

    private static final String JOB_IDLE = "idle";
    private static final String JOB_FOLLOW = "follow";
    private static final String JOB_STAND = "stand";

    private final UUID residentId;
    private final String residentName;
    private String jobKey = "";
    /** 0 = WORK，1 = FREE，2 = SLEEP（服务端枚举顺序）。 */
    private int phase = 1;
    /** 本地递减后的剩余 tick。 */
    private int remainingTicks;
    private boolean hasWork;
    private boolean hasBed;
    private String workZoneName = "";

    private final List<WpButton> buttons = new ArrayList<>();
    private WpButton followButton;
    private WpButton standButton;
    private WpButton workButton;
    private WpButton idleButton;
    private WpButton sleepButton;
    private WpButton supplyButton;
    private WpButton chatButton;
    private WpButton inventoryButton;
    private WpButton bedButton;

    private InteractHudScreen(UUID residentId, String residentName) {
        super(Component.literal(residentName));
        this.residentId = residentId;
        this.residentName = residentName;
    }

    /** 服务端发「打开」时调（客户端）。 */
    public static void open(UUID residentId, String residentName) {
        Minecraft.getInstance().setScreen(new InteractHudScreen(residentId, residentName));
    }

    /** 收到状态快照：只更新同一居民的 HUD。 */
    public static void update(ResidentInteractStatePayload payload) {
        if (Minecraft.getInstance().screen instanceof InteractHudScreen hud
                && hud.residentId.equals(payload.resident())) {
            hud.apply(payload);
        }
    }

    /** 服务端强制关闭（受伤 / 走远 / 死亡 / 登出）：关界面但不再发关闭包。 */
    public static void forceClose(UUID residentId) {
        if (Minecraft.getInstance().screen instanceof InteractHudScreen hud
                && hud.residentId.equals(residentId)) {
            Minecraft.getInstance().setScreen(null);
        }
    }

    private void apply(ResidentInteractStatePayload payload) {
        this.jobKey = payload.jobKey();
        this.phase = payload.phase();
        this.remainingTicks = payload.remainingTicks();
        this.hasWork = payload.hasWork();
        this.hasBed = payload.hasBed();
        this.workZoneName = payload.workZoneName();
        this.refreshButtons();
    }

    @Override
    protected void init() {
        this.buttons.clear();

        // ---- 左列：模式组 ----
        this.followButton = actionButton(Action.FOLLOW, "gui.worldplayers.interact.follow");
        this.standButton = actionButton(Action.STAND, "gui.worldplayers.interact.stand");
        this.workButton = actionButton(Action.WORK, "gui.worldplayers.interact.work");
        this.idleButton = actionButton(Action.IDLE, "gui.worldplayers.interact.idle");
        this.sleepButton = actionButton(Action.SLEEP, "gui.worldplayers.interact.sleep");
        this.followButton.tooltip(() -> isJob(JOB_FOLLOW)
            ? Component.translatable("gui.worldplayers.interact.tooltip.current") : null);
        this.standButton.tooltip(() -> isJob(JOB_STAND)
            ? Component.translatable("gui.worldplayers.interact.tooltip.current") : null);
        this.workButton.tooltip(() -> {
            if (!this.hasWork) {
                return Component.translatable("gui.worldplayers.interact.tooltip.no_work");
            }
            return isCurrentWork() ? workTimeLine() : null;
        });
        this.idleButton.tooltip(() -> isCurrentFree() ? freeTimeLine() : null);
        this.sleepButton.tooltip(() -> this.hasBed
            ? null : Component.translatable("gui.worldplayers.interact.tooltip.no_bed"));
        // 基地补给（0.3.4alpha11）：在「回家休息」下方；按下即发动作并关掉 HUD
        // 0.3.4alpha12：按钮不要 hover 提示（主人要求，其他按钮保持原样）
        this.supplyButton = actionButton(Action.SUPPLY, "gui.worldplayers.interact.supply");
        this.supplyButton.onPress(() -> {
            this.send(Action.SUPPLY);
            this.onClose();
        });

        WpButtonBar left = new WpButtonBar(WpButtonBar.Axis.VERTICAL, SPACING);
        left.add(this.followButton).add(this.standButton).add(this.workButton)
            .add(this.idleButton).add(this.sleepButton).add(this.supplyButton);
        // 左列往下让出左上角的「名字 + 工作地点」（2026-12-11 晚主人：只移左列）。
        // 屏幕太矮（例如 GUI 缩放拉满、窗口只有 120 高）时优先保证整列不越出屏幕底。
        int leftTop = Math.min(LEFT_BUTTON_TOP,
            Math.max(TOP_MARGIN, this.height - left.height() - 6));
        left.layoutTopLeft(LEFT_MARGIN, leftTop);

        // ---- 右列：互动组 ----
        this.chatButton = actionButton(Action.CHAT, "gui.worldplayers.interact.chat");
        // 聊天：先让服务端把台词发出来，再关 HUD（主人 2026-12-11 晚：聊天时不要两个界面叠着）
        this.chatButton.onPress(() -> {
            this.send(Action.CHAT);
            this.onClose();
        });
        this.inventoryButton = actionButton(Action.INVENTORY, "gui.worldplayers.interact.inventory");
        this.bedButton = actionButton(Action.BIND_BED, "gui.worldplayers.interact.bed");
        // 分配床铺：客户端先进绑定模式（原有 HUD），再关掉互动 HUD
        this.bedButton.onPress(() -> {
            BedBindMode.enterAssign(this.residentId);
            this.onClose();
        });

        WpButtonBar right = new WpButtonBar(WpButtonBar.Axis.VERTICAL, SPACING);
        right.add(this.chatButton).add(this.inventoryButton).add(this.bedButton);
        right.layoutTopRight(this.width, RIGHT_MARGIN, TOP_MARGIN);

        for (WpButton button : this.buttons) {
            this.addRenderableWidget(button);
        }
        this.refreshButtons();
    }

    private WpButton actionButton(Action action, String labelKey) {
        WpButton button = WpButton.of(0, 0, BUTTON_WIDTH, BUTTON_HEIGHT,
                Component.translatable(labelKey), () -> this.send(action));
        this.buttons.add(button);
        return button;
    }

    private void send(Action action) {
        PacketDistributor.sendToServer(
            new ResidentInteractActionPayload(this.residentId, action.ordinal()));
    }

    /** 按最新状态刷新每个按钮的「可点 / 当前状态」。 */
    private void refreshButtons() {
        if (this.followButton == null) {
            return;
        }
        boolean idle = isJob(JOB_IDLE) || this.jobKey.isEmpty();
        this.followButton.state(true, isJob(JOB_FOLLOW));
        this.standButton.state(true, isJob(JOB_STAND));
        // 工作：有工作区才可点；工作阶段 + 自由活动模式下 = 已按下
        this.workButton.state(this.hasWork, idle && this.phase == 0);
        // 自由活动：自由阶段 + 自由活动模式下 = 已按下
        this.idleButton.state(true, idle && this.phase == 1);
        // 回家休息：有床才可点；休息阶段 = 已按下
        this.sleepButton.state(this.hasBed, this.hasBed && this.phase == 2);
        // 基地补给：永远可点（没有基地时居民会随机说「找不到基地」聊天池）
        this.supplyButton.state(true, false);
        this.chatButton.state(true, false);
        this.inventoryButton.state(true, false);
        // 分配床铺只在流浪（无床）时出现
        this.bedButton.state(true, false);
        this.bedButton.visible = !this.hasBed;
    }

    private boolean isJob(String job) {
        return job.equals(this.jobKey);
    }

    private boolean isCurrentWork() {
        return (isJob(JOB_IDLE) || this.jobKey.isEmpty()) && this.phase == 0;
    }

    private boolean isCurrentFree() {
        return (isJob(JOB_IDLE) || this.jobKey.isEmpty()) && this.phase == 1;
    }

    private Component workTimeLine() {
        return Component.translatable("gui.worldplayers.interact.tooltip.work_time",
            formatMmSs(this.remainingTicks));
    }

    private Component freeTimeLine() {
        return Component.translatable("gui.worldplayers.interact.tooltip.free_time",
            formatMmSs(this.remainingTicks));
    }

    @Override
    public void tick() {
        super.tick();
        if (this.phase != 2 && this.remainingTicks > 0) {
            this.remainingTicks--;
        }
    }

    /** 完全透明：不画菜单背景、不模糊世界（主人 2026-12-11 要求）。 */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);

        // 左上角：名字 + 工作地点（不再显示「状态：游荡」、倒计时、有工作 / 有床）
        int x = LEFT_MARGIN;
        int y = TOP_MARGIN;
        graphics.drawString(this.font, this.residentName, x, y, 0xFFFFFF, true);
        y += 12;
        graphics.drawString(this.font,
            Component.translatable("gui.worldplayers.interact.line.workplace",
                this.workZoneName.isEmpty()
                    ? Component.translatable("gui.worldplayers.interact.none")
                    : Component.literal(this.workZoneName)),
            x, y, 0xC0C0C0, true);

        graphics.drawCenteredString(this.font,
            Component.translatable("gui.worldplayers.interact.hint"),
            this.width / 2, this.height - 16, 0x909090);

        // 提示最后画，别被兄弟按钮盖住
        for (WpButton button : this.buttons) {
            button.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    /** 与服务端 {@code ScheduleService#formatMmSs} 同一口径（倒计时向上取整）。 */
    private static String formatMmSs(int ticks) {
        if (ticks <= 0) {
            return "00:00";
        }
        int totalSeconds = (ticks + 19) / 20;
        return String.format("%02d:%02d", totalSeconds / 60, totalSeconds % 60);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_E) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (this.minecraft == null) {
            return;
        }
        this.minecraft.setScreen(null);
        PacketDistributor.sendToServer(new ResidentInteractClosePayload(this.residentId));
    }

    /** 单人游戏不暂停（与 MCA 一致）。 */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 调试用：当前显示的是哪个居民。 */
    public UUID residentId() {
        return this.residentId;
    }
}
