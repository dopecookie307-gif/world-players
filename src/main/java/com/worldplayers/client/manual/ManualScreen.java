package com.worldplayers.client.manual;

import com.mojang.blaze3d.systems.RenderSystem;
import com.worldplayers.client.ManualTheme;
import com.worldplayers.client.ManualThemes;
import com.worldplayers.client.ZoneStore;
import com.worldplayers.ui.widget.WpPaintedButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import org.lwjgl.glfw.GLFW;

import static com.worldplayers.client.manual.ManualLayout.*;


/**
 * 居民手册页面（外壳）。
 *
 * <p>布局：纸的左侧是一列侧边栏（栏位 = 图标 + 名称），右侧是当前栏位的内容。
 * 三类页面各自在 {@code client/manual/} 下：成员列表 / 区域选择 / 手册渲染；
 * 本类只保留窗口生命周期、纸张 / 侧边栏外框与输入分派。</p>
 *
 * <p>声音：打开随机播一个原版翻页音效；点 ✕ / 切栏位 / 勾选 / 编辑按钮播 UI 按钮音效；
 * 按 E 或 ESC 关闭时**不发声**。</p>
 */
public class ManualScreen extends Screen {
    /** 页面主题（子页面共享；只读）。 */
    public ManualTheme theme = ManualThemes.current();
    /** 侧边栏显示顺序（存的是栏位 id）。 */
    public final int[] order = new int[TAB_COUNT];
    /** 当前栏位。 */
    public int currentTab = TAB_REGION;
    /** 通用绘制原语（子页面共享）。 */
    final ManualUi ui;

    private final RandomSource random = RandomSource.create();

    private int pageLeft;
    private int pageTop;
    private int pageW;
    private int pageH;
    private float pageScale = 1.0F;

    private boolean pageTurnPlayed;

    /** 初始页是否已经定过（窗口缩放会重新 init，不能每次都重置页签）。 */
    private boolean tabInitialized;

    /** 打开时想直接定位到哪个栏位（-1 = 默认「区域选择」）。 */
    private int pendingTab = -1;
    /** 打开时想直接进入哪个工作区类型子类（null = 类型列表）。 */
    private String pendingZoneType;
    /** 区域子类页返回时是否回「基地仓储」栏（从基地仓储的「基地 >」进来的）。 */
    private boolean regionBackToStorage;

    final ManualSidebar sidebar;
    private final ManualMemberPage memberPage;
    private final ManualZonePage zonePage;
    private final ManualRenderPage renderPage;
    private final ManualStoragePage storagePage;

    public ManualScreen() {
        this(-1, null);
    }

    public ManualScreen(int initialTab) {
        this(initialTab, null);
    }

    public ManualScreen(int initialTab, String initialZoneType) {
        this(initialTab, initialZoneType, false);
    }

    public ManualScreen(int initialTab, String initialZoneType, boolean regionBackToStorage) {
        super(Component.translatable("gui.worldplayers.manual.title"));
        this.ui = new ManualUi(this);
        this.sidebar = new ManualSidebar(this);
        this.memberPage = new ManualMemberPage(this);
        this.zonePage = new ManualZonePage(this);
        this.renderPage = new ManualRenderPage(this);
        this.storagePage = new ManualStoragePage(this);
        this.sidebar.loadOrder();
        this.pendingTab = initialTab;
        this.pendingZoneType = initialZoneType;
        this.regionBackToStorage = regionBackToStorage;
    }

    /** 供子页面读取字体。 */
    public net.minecraft.client.gui.Font font() {
        return this.font;
    }

    /** 供子页面读取 Minecraft 实例。 */
    public Minecraft minecraft() {
        return this.minecraft;
    }

    public float toPageX(double mouseX) {
        return (float) ((mouseX - this.pageLeft) / this.pageScale);
    }

    public float toPageY(double mouseY) {
        return (float) ((mouseY - this.pageTop) / this.pageScale);
    }

    /** 客户端入口：右键手册打开这一页。 */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new ManualScreen());
    }

    /** 从只读居民界面返回：直接开在「成员列表」页。 */
    public static void openMembers() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new ManualScreen(TAB_MEMBERS));
    }

    /** 物品允许页返回：开在「基地仓储 → 所有物品」页（2026-12-15 晚）。 */
    public static void openStorage() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new ManualScreen(TAB_STORAGE));
    }

    /** 从工作区详情页返回：开在「区域选择」页，并回到对应的类型子类。 */
    public static void openRegion(@javax.annotation.Nullable String zoneType) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new ManualScreen(TAB_REGION, zoneType));
    }

    /** 从「基地仓储 → 基地 >」打开的区域子类：返回时回基地仓储栏。 */
    public static void openRegion(@javax.annotation.Nullable String zoneType, boolean backToStorage) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new ManualScreen(TAB_REGION, zoneType, backToStorage));
    }

    /** 当前区域子类页是不是从基地仓储进来的。 */
    boolean regionBackToStorage() {
        return this.regionBackToStorage;
    }

    /** 「基地仓储 → 基地 >」：切到区域选择的基地子类列表。 */
    void openBaseListFromStorage() {
        this.regionBackToStorage = true;
        this.currentTab = TAB_REGION;
        this.zonePage.enterZoneType(com.worldplayers.resident.WorkZone.TYPE_BASE);
    }

    /** 区域子类页的「返回」：从基地仓储进来的回基地仓储，否则回类型列表。 */
    private void backFromZoneSubPage() {
        if (this.regionBackToStorage) {
            this.regionBackToStorage = false;
            this.zonePage.backToTypeList();
            this.currentTab = TAB_STORAGE;
            this.storagePage.onOpen();
            return;
        }
        this.zonePage.backToTypeList();
    }

    /** 类型 → 物品图标（详情页 / 区域规划器共用）。 */
    public static net.minecraft.world.item.ItemStack zoneIcon(String type) {
        return ManualUi.zoneIcon(type);
    }

    /** 类型 → 语言键（详情页共用）。 */
    public static String typeKey(String type) {
        return ManualUi.typeKey(type);
    }

    /** 类型 → 语言键（手册内共用）。 */
    public static String zoneTypeKey(String type) {
        return ManualUi.zoneTypeKey(type);
    }

    /** 静态版图标边框：详情页也画同样的边框。 */
    public static void drawIconBorderStatic(GuiGraphics gui, ManualTheme theme,
                                            int x, int y, int size) {
        ManualUi.drawIconBorderStatic(gui, theme, x, y, size);
    }

    // ------------------------------------------------------------------
    // 生命周期 / 布局
    // ------------------------------------------------------------------

    @Override
    protected void init() {
        super.init();
        this.theme = ManualThemes.current();
        if (this.pendingTab >= 0) {
            this.currentTab = this.pendingTab;
            this.pendingTab = -1;
            this.tabInitialized = true;
        } else if (!this.tabInitialized) {
            // 默认打开**左侧边栏最顶端的栏位**（跟随玩家已编辑的顺序）；窗口缩放不会把玩家翻到的页重置
            this.currentTab = this.order[0];
            this.tabInitialized = true;
        }
        if (this.pendingZoneType != null) {
            this.zonePage.openType(this.pendingZoneType);
            this.pendingZoneType = null;
        }
        // 扫一遍农田区域的作物，给清单右下角的小图标用（内部有 500ms 节流）
        ZoneStore.refreshCrops();
        // 基地仓储：打开到这一页时请服务端重发一份基地快照（基地阶段 1，0.3.4alpha4）
        if (this.currentTab == TAB_STORAGE) {
            this.storagePage.onOpen();
        }
        // 成员列表：每次打开手册都让服务端补发一份最新成员（招募/死亡/绑定都会变）
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
            new com.worldplayers.network.BedBindPayload(
                com.worldplayers.network.BedBindPayload.REQUEST_LIST, new java.util.UUID(0L, 0L)));

        // 打开页面 → 随机一个原版翻页音效（窗口尺寸变化会重新 init，别重复响）
        if (!this.pageTurnPlayed && this.minecraft != null) {
            this.pageTurnPlayed = true;
            this.playPageTurn();
        }

        // 纸张比居民 GUI（176×300）大一圈；侧边栏在纸张左边，一起算进宽度
        float sideW = SIDEBAR_W + SIDEBAR_GAP;
        float fitH = (this.height - 2 * (CLOSE_SIZE + CLOSE_GAP + 4)) / (float) this.theme.pageHeight();
        float fitW = (this.width - 24) / (sideW + this.theme.pageWidth());
        this.pageScale = Math.min(1.0F, Math.min(fitH, fitW));

        this.pageW = Math.max(1, Math.round(this.theme.pageWidth() * this.pageScale));
        this.pageH = Math.max(1, Math.round(this.theme.pageHeight() * this.pageScale));

        int totalW = Math.round(sideW * this.pageScale) + this.pageW;
        this.pageLeft = (this.width - totalW) / 2 + Math.round(sideW * this.pageScale);
        this.pageTop = Math.max(CLOSE_SIZE + CLOSE_GAP + 2, (this.height - this.pageH) / 2);

        // 窗口尺寸变了，拖动状态作废
        this.sidebar.resetDrag();
        this.zonePage.resetDrag();
        this.renderPage.resetDrag();
    }

    // ------------------------------------------------------------------
    // 渲染
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(guiGraphics, mouseX, mouseY, partialTick);

        // 纸张投影
        guiGraphics.fill(this.pageLeft + 3, this.pageTop + 3,
            this.pageLeft + this.pageW + 3, this.pageTop + this.pageH + 3, 0x66000000);

        float pageX = this.toPageX(mouseX);
        float pageY = this.toPageY(mouseY);

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(this.pageLeft, this.pageTop, 0.0F);
        guiGraphics.pose().scale(this.pageScale, this.pageScale, 1.0F);

        this.renderPage(guiGraphics);
        // 编辑顺序 / 工作区子类页：侧边栏（和它的编辑羽毛）都不画
        if (!this.zonePage.isEditingZoneOrder() && !this.zonePage.isInSubPage()) {
            this.sidebar.render(guiGraphics, pageX, pageY);
        }
        this.renderContent(guiGraphics, pageX, pageY);
        this.renderDragGhost(guiGraphics, pageX, pageY);

        guiGraphics.pose().popPose();

        this.renderClose(guiGraphics, mouseX, mouseY);
        if (this.zonePage.isInSubPage()) {
            this.renderSubBack(guiGraphics, mouseX, mouseY);
        }
        this.renderButtonTooltip(guiGraphics, mouseX, mouseY);
        // 成员框悬浮提示必须在**屏幕坐标系**里画（放在 pose pop 之后），否则会被页面缩放叠加两次 → 远离鼠标
        if (this.currentTab == TAB_MEMBERS) {
            this.memberPage.renderTooltip(guiGraphics, mouseX, mouseY, pageX, pageY);
        }
    }

    private void renderContent(GuiGraphics guiGraphics, float pageX, float pageY) {
        if (this.currentTab == TAB_REGION) {
            this.zonePage.render(guiGraphics, pageX, pageY);
            return;
        }
        if (this.currentTab == TAB_MEMBERS) {
            this.memberPage.render(guiGraphics, pageX, pageY);
            return;
        }
        if (this.currentTab == TAB_RENDER) {
            this.renderPage.render(guiGraphics);
            return;
        }
        if (this.currentTab == TAB_STORAGE) {
            this.storagePage.render(guiGraphics, pageX, pageY);
        }
    }

    // ------------------------------------------------------------------
    // 工作区子类页：左上角 ← 返回（纸张外面，跟详情页同款）
    // ------------------------------------------------------------------

    private int subBackX() {
        return this.pageLeft - CLOSE_SIZE - 4;
    }

    private int subBackY() {
        return this.pageTop - CLOSE_SIZE - 4;
    }

    private boolean isOverSubBack(double mouseX, double mouseY) {
        int x = subBackX();
        int y = subBackY();
        return mouseX >= x && mouseX <= x + CLOSE_SIZE && mouseY >= y && mouseY <= y + CLOSE_SIZE;
    }

    private void renderSubBack(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int x = subBackX();
        int y = subBackY();
        boolean hovered = isOverSubBack(mouseX, mouseY);
        guiGraphics.fill(x, y, x + CLOSE_SIZE, y + CLOSE_SIZE,
            hovered ? this.theme.closeHoverColor() : this.theme.closeColor());
        WpPaintedButton.arrowLeft(guiGraphics, x, y, this.theme.closeGlyphColor());
    }

    /**
     * 悬浮提示分派：成员页羽毛 / 招募按钮 → 区域羽毛 → 渲染禁行 → 类型说明 → 侧边栏羽毛。
     * 用屏幕坐标画（不跟纸张缩放走），和原版 tooltip 一样。
     */
    private void renderButtonTooltip(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (this.sidebar.dragActive() || this.zonePage.dragActive()) {
            return;
        }
        float pageX = this.toPageX(mouseX);
        float pageY = this.toPageY(mouseY);
        if (this.memberPage.buttonTooltip(guiGraphics, mouseX, mouseY, pageX, pageY)) {
            return;
        }
        if (this.zonePage.featherTooltip(guiGraphics, mouseX, mouseY, pageX, pageY)) {
            return;
        }
        if (this.currentTab == TAB_RENDER
                && this.renderPage.tooltip(guiGraphics, mouseX, mouseY, pageX, pageY)) {
            return;
        }
        if (this.zonePage.typeTooltip(guiGraphics, mouseX, mouseY, pageX, pageY)) {
            return;
        }
        if (this.zonePage.isInSubPage()) {
            return;
        }
        this.sidebar.renderTooltip(guiGraphics, mouseX, mouseY, pageX, pageY);
    }

    /** 画纸张本身（8 参 blit：显式给纹理尺寸，否则会被按 256×256 采样拉伸）。 */
    private void renderPage(GuiGraphics guiGraphics) {
        boolean tinted = this.theme.hasTint();
        if (tinted) {
            RenderSystem.setShaderColor(this.theme.tintRed(), this.theme.tintGreen(),
                this.theme.tintBlue(), 1.0F);
        }
        guiGraphics.blit(this.theme.pageTexture(), 0, 0, 0, 0,
            this.theme.pageWidth(), this.theme.pageHeight(),
            this.theme.textureWidth(), this.theme.textureHeight());
        if (tinted) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    /** 拖拽中的元素跟着鼠标走（画在最上层）：成员行 → 类型行 → 侧边栏栏位。 */
    private void renderDragGhost(GuiGraphics guiGraphics, float pageX, float pageY) {
        if (this.currentTab == TAB_MEMBERS && this.memberPage.dragActive()) {
            this.memberPage.renderDragGhost(guiGraphics, pageX, pageY);
            return;
        }
        if (this.zonePage.typeDragActive()) {
            this.zonePage.renderDragGhost(guiGraphics, pageX, pageY);
            return;
        }
        if (!this.sidebar.dragActive() || this.zonePage.isInSubPage()) {
            return;
        }
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(0.0F, 0.0F, 400.0F);
        int x = Math.round(pageX - TAB_W / 2.0F);
        int y = Math.round(pageY - TAB_H / 2.0F);
        this.sidebar.drawTab(guiGraphics, x, y, this.sidebar.dragTabId(), false, false, 0.85F);
        guiGraphics.pose().popPose();
    }

    // ------------------------------------------------------------------
    // ✕（在纸张外面，右上角）
    // ------------------------------------------------------------------

    private int closeX() {
        return this.pageLeft + this.pageW + CLOSE_GAP;
    }

    private int closeY() {
        return this.pageTop - CLOSE_SIZE - CLOSE_GAP;
    }

    private boolean isOverClose(double mouseX, double mouseY) {
        int x = closeX();
        int y = closeY();
        return mouseX >= x && mouseX <= x + CLOSE_SIZE && mouseY >= y && mouseY <= y + CLOSE_SIZE;
    }

    private void renderClose(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int x = closeX();
        int y = closeY();
        boolean hovered = isOverClose(mouseX, mouseY);

        guiGraphics.fill(x, y, x + CLOSE_SIZE, y + CLOSE_SIZE,
            hovered ? this.theme.closeHoverColor() : this.theme.closeColor());
        guiGraphics.fill(x, y, x + CLOSE_SIZE, y + 1, 0x55FFFFFF);
        guiGraphics.fill(x, y + CLOSE_SIZE - 1, x + CLOSE_SIZE, y + CLOSE_SIZE, 0x44000000);
        guiGraphics.drawCenteredString(this.font(), "\u2715", x + CLOSE_SIZE / 2,
            y + (CLOSE_SIZE - 8) / 2, this.theme.closeGlyphColor());
    }

    // ------------------------------------------------------------------
    // 输入
    // ------------------------------------------------------------------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        // ✕：按钮音效 + 关
        if (isOverClose(mouseX, mouseY)) {
            this.playButtonClick();
            this.onClose();
            return true;
        }

        float pageX = this.toPageX(mouseX);
        float pageY = this.toPageY(mouseY);

        // 工作区子类页：左上角 ← 返回（从基地仓储进来的回基地仓储；按钮音效）
        if (this.zonePage.isInSubPage() && isOverSubBack(mouseX, mouseY)) {
            this.playButtonClick();
            this.backFromZoneSubPage();
            return true;
        }

        // 编辑工作区 / 类型顺序：只认羽毛（保存）和清单拖拽，其它点击一律无效
        if (this.zonePage.handleEditClick(pageX, pageY)) {
            return true;
        }

        // 侧边栏（编辑按钮 + 栏位）：只存在于类型列表视图
        int beforeTab = this.currentTab;
        if (!this.zonePage.isInSubPage() && this.sidebar.handleClick(pageX, pageY)) {
            if (this.currentTab != beforeTab && this.currentTab == TAB_STORAGE) {
                this.storagePage.onOpen();
            }
            return true;
        }

        // 勾选项（仅「手册渲染」页）
        if (this.currentTab == TAB_RENDER && this.renderPage.handleClick(pageX, pageY)) {
            return true;
        }

        // 「成员列表」页
        if (this.currentTab == TAB_MEMBERS) {
            if (this.memberPage.handleClick(pageX, pageY)) {
                return true;
            }
            return super.mouseClicked(mouseX, mouseY, button);
        }

        // 「基地仓储」页（基地阶段 1，0.3.4alpha4）
        if (this.currentTab == TAB_STORAGE) {
            if (this.storagePage.handleClick(pageX, pageY)) {
                return true;
            }
            return super.mouseClicked(mouseX, mouseY, button);
        }

        // 「区域选择」页
        if (this.currentTab == TAB_REGION && this.zonePage.handleClick(pageX, pageY)) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        float pageX = this.toPageX(mouseX);
        float pageY = this.toPageY(mouseY);
        if (this.currentTab == TAB_RENDER && this.renderPage.scroll(pageX, pageY, scrollY)) {
            return true;
        }
        if (this.currentTab == TAB_REGION && this.zonePage.scrollTypeList(pageX, pageY, scrollY)) {
            return true;
        }
        if (this.currentTab == TAB_MEMBERS && this.memberPage.scroll(pageX, pageY, scrollY)) {
            return true;
        }
        if (this.currentTab == TAB_STORAGE && this.storagePage.scroll(pageX, pageY, scrollY)) {
            return true;
        }
        if (this.currentTab == TAB_REGION && this.zonePage.scrollZoneList(pageX, pageY, scrollY)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        float pageX = this.toPageX(mouseX);
        float pageY = this.toPageY(mouseY);
        if (this.renderPage.drag(pageY)) {
            return true;
        }
        if (this.currentTab == TAB_REGION && this.zonePage.dragType(pageX, pageY)) {
            return true;
        }
        if (this.currentTab == TAB_MEMBERS && this.memberPage.drag(pageX, pageY)) {
            return true;
        }
        if (this.currentTab == TAB_STORAGE && this.storagePage.drag(pageX, pageY)) {
            return true;
        }
        if (this.currentTab == TAB_REGION && this.zonePage.dragZone(pageX, pageY)) {
            return true;
        }
        if (this.sidebar.dragActive()) {
            this.sidebar.dragTo(pageX, pageY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        float pageX = this.toPageX(mouseX);
        float pageY = this.toPageY(mouseY);
        if (this.renderPage.release()) {
            return true;
        }
        if (this.currentTab == TAB_REGION && this.zonePage.releaseType(pageX, pageY)) {
            return true;
        }
        if (this.currentTab == TAB_MEMBERS && this.memberPage.release(pageX, pageY)) {
            return true;
        }
        if (this.currentTab == TAB_STORAGE && this.storagePage.release()) {
            return true;
        }
        if (this.currentTab == TAB_REGION && this.zonePage.releaseZone(pageX, pageY)) {
            return true;
        }
        if (this.sidebar.dragActive()) {
            this.sidebar.release(pageX, pageY);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // E / ESC：工作区子类页先返回类型列表；类型列表页关闭手册（都不发声）
        if (keyCode == GLFW.GLFW_KEY_E || keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (this.zonePage.isInSubPage()) {
                this.backFromZoneSubPage();
                return true;
            }
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // 音效
    // ------------------------------------------------------------------

    /** 原版 UI 按钮音效（✕ / 切栏位 / 勾选 / 编辑按钮）。 */
    public void playButtonClick() {
        if (this.minecraft == null) {
            return;
        }
        this.minecraft.getSoundManager().play(
            SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
    }

    /** 打开页面：播原版书页翻动音效（原版内部会随机挑一个书页变体）。 */
    private void playPageTurn() {
        if (this.minecraft == null) {
            return;
        }
        float pitch = 0.95F + this.random.nextFloat() * 0.1F;
        this.minecraft.getSoundManager().play(
            SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, pitch));
    }
}
