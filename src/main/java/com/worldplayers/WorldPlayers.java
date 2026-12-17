package com.worldplayers;

import com.mojang.logging.LogUtils;
import com.worldplayers.config.WPClientConfig;
import com.worldplayers.network.ResidentSettingsPayload;
import com.worldplayers.registry.WPEntities;
import com.worldplayers.registry.WPItems;
import com.worldplayers.registry.WPMenus;
import com.worldplayers.resident.ResidentEntity;
import com.worldplayers.resident.ResidentSkins;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

/**
 * World Players —— 由 Folkways 的居民（Resident）部分裁剪而来的、与玩家共享渲染与行为的 NPC 框架。
 */
@Mod(WorldPlayers.MOD_ID)
public class WorldPlayers {
    public static final String MOD_ID = "worldplayers";
    public static final Logger LOGGER = LogUtils.getLogger();

    public WorldPlayers(IEventBus modEventBus, ModContainer modContainer) {
        WPEntities.ENTITY_TYPES.register(modEventBus);
        WPItems.ITEMS.register(modEventBus);
        WPMenus.MENUS.register(modEventBus);
        // WP 独立创造物品栏（v0.3.1：路径笔等物品统一放这里）
        com.worldplayers.registry.WPCreativeTabs.TABS.register(modEventBus);
        modEventBus.addListener(WorldPlayers::onCommonSetup);
        modEventBus.addListener(WorldPlayers::onEntityAttributes);
        modEventBus.addListener(WorldPlayers::onRegisterPayloads);
        // 客户端配置：手册页面里的勾选项直接改这里（手持手册时的渲染开关）
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.CLIENT,
            WPClientConfig.SPEC);
        // 服务端配置：招募消耗的食物数量等规则（跟着存档走）
        modContainer.registerConfig(net.neoforged.fml.config.ModConfig.Type.SERVER,
            com.worldplayers.config.WPServerConfig.SPEC);
        // 调试命令（/worldplayers mood <0-100>）：临时的心情测试入口
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            com.worldplayers.command.WPCommands::register);
        // 敌对生物的仇恨清单：任何实现了 Enemy 的生物都会被补一个「打居民」的目标
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WorldPlayers::onEntityJoin);
        // 防"地底互相锁死"：怪物从没见过这个居民时，不许一直恨它
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WorldPlayers::onEntityTick);
        // Modular Golems（软兼容，没装就空转）：傀儡和居民永远不把对方设成目标
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            com.worldplayers.compat.modulargolems.ModularGolemsCompat::onLivingChangeTarget);
        // 调试棒：左键点居民 = 选中，不是攻击
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WorldPlayers::onAttackEntity);
        // 调试棒多选（T3）：断线时清掉选中表
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WorldPlayers::onPlayerLoggedOut);
        // 工作区域：玩家进世界时把已储存列表同步给他
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WorldPlayers::onPlayerLoggedIn);
        // 招募 / 床铺绑定（主人 2026-11-20）：绑定模式的右键、已绑定床不可互动、左键退出
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            com.worldplayers.resident.BedBinder::onRightClickBlock);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            com.worldplayers.resident.BedBinder::onLeftClickBlock);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            com.worldplayers.resident.BedBinder::onAttackEntity);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            com.worldplayers.resident.BedBinder::onLoggedOut);
        // 床被破坏 → 解除绑定
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            com.worldplayers.resident.BedBinder::onBlockBreak);
        // 独立工作方块被破坏 → 全服提示并移出登记表（基地阶段 1，0.3.4alpha4）
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            com.worldplayers.server.BaseActions::onBlockBreak);
        // 居民击杀的经验（0.3.3alpha3，24 号 F）：原版只认玩家击杀，这里按击杀功劳补一份
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            com.worldplayers.resident.ResidentKillReward::onLivingDeath);
        // 有床居民的死亡复活队列
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WorldPlayers::onServerTick);
        // 0.3.4alpha16：居民箭矢不受受击无敌帧限制（多箭连续命中时后面的箭会被原版弹开、不造成伤害）
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WorldPlayers::onLivingIncomingDamage);
        // 0.3.4alpha17：居民箭矢命中前诊断 / 穿透己方居民（不误伤、不被己方盾牌挡下）
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(WorldPlayers::onProjectileImpact);
    }

    /** 每 tick 推进「5 秒后床边复活」队列。 */
    private static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        com.worldplayers.resident.ResidentRevival.tick(event.getServer());
        // 居民生成后合并刷新成员列表（同一 tick 只发一次；2026-11-22）
        com.worldplayers.resident.BedBinder.flushSync(event.getServer());
        // 居民自己开过的门：走远了 / 超时就关上
        com.worldplayers.resident.ResidentDoors.tick(event.getServer());
        // 居民聊天 2 秒排队的出口（主人 2026-11-23：同时两条要排队、隔 2 秒发）
        com.worldplayers.resident.ResidentChat.tick(event.getServer());
        // 流浪居民死亡 1 秒后的黄色「离开游戏」讯息（0.3.4alpha14）
        com.worldplayers.resident.ResidentLeaveNotice.tick(event.getServer());
        // 调试棒：手持时给已选居民刷发光（内部 20 tick 节流）
        com.worldplayers.item.WandSelection.tick(event.getServer());
    }

    /** 工作区域列表同步（v0.2.12）：进世界先发一份，之后每次保存也会广播。 */
    private static void onPlayerLoggedIn(
            net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
            com.worldplayers.resident.WorkZoneData data =
                com.worldplayers.resident.WorkZoneData.get(player.serverLevel());
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                player, new com.worldplayers.network.ZoneListPayload(data.zones()));
            // 路径网（v0.3.1）：登录先发一整张，之后每次改动再广播
            com.worldplayers.resident.path.PathNetworkData pathNet =
                com.worldplayers.resident.path.PathNetworkData.get(player.serverLevel());
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                player, new com.worldplayers.network.PathSyncPayload(pathNet.nodes(), pathNet.segments()));
            // 成员列表（成员列表页 / 绑定床铺模式判断床归属）
            com.worldplayers.resident.BedBinder.syncAll(player.server);
            // 招募消耗数量（手册按钮的悬浮提示要按服务端配置浮动）
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new com.worldplayers.network.RecruitCostPayload(
                    com.worldplayers.config.WPServerConfig.recruitFoodCost()));
            // 基地内容快照（基地阶段 2，0.3.4alpha4）：登录先发一份，之后打开手册再刷新
            com.worldplayers.domain.service.BaseService.syncTo(player);
            // 物品允许策略（阶段 2，2026-12-15 晚）：全局一份，登录先发一份
            com.worldplayers.domain.service.ItemAllowanceService.syncTo(player);
            // 步骤 5（0.3.4alpha10）：首次进入世界赠送一本居民手册（玩家持久数据记已送标记）
            giftManualOnce(player);
        }
    }

    /**
     * 首次进世界赠送居民手册（可在服务端配置里关掉，默认开）。
     *
     * <p>用玩家持久数据记标记：每个玩家在每个世界只送一次。背包满了就掉在脚下；
     * 顺手补授「别忘了市长梦」——原版 inventory_changed 触发器在登录时不一定触发。</p>
     */
    private static void giftManualOnce(net.minecraft.server.level.ServerPlayer player) {
        if (!com.worldplayers.config.WPServerConfig.giftManualOnFirstJoin()
                || player.isSpectator()) {
            return;
        }
        net.minecraft.nbt.CompoundTag data = player.getPersistentData();
        if (data.getBoolean("worldplayers_manual_gifted")) {
            return;
        }
        data.putBoolean("worldplayers_manual_gifted", true);
        net.minecraft.world.item.ItemStack manual = new net.minecraft.world.item.ItemStack(
            com.worldplayers.registry.WPItems.RESIDENT_MANUAL.get());
        if (!player.getInventory().add(manual)) {
            player.drop(manual, false);
        }
        com.worldplayers.server.Achievements.award(player,
            com.worldplayers.server.Achievements.MAYOR_DREAM, "obtained_manual");
    }

    /** 断线：清掉调试棒的选中表（T3）。 */
    private static void onPlayerLoggedOut(
            net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        com.worldplayers.item.WandSelection.clear(event.getEntity());
    }

    /** 调试棒左键点中居民：选中/取消并取消这次攻击（远处由客户端 {@code WandInputHandler} 发包处理）。 */
    private static void onAttackEntity(
            net.neoforged.neoforge.event.entity.player.AttackEntityEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        net.minecraft.world.item.ItemStack stack = event.getEntity().getMainHandItem();
        if (!(stack.getItem() instanceof com.worldplayers.item.ResidentWandItem)) {
            return;
        }
        if (!(event.getTarget() instanceof ResidentEntity resident)) {
            return;
        }
        event.setCanceled(true);
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
            com.worldplayers.item.WandSelection.toggle(player, resident);
        }
    }

    /**
     * 怪物一 tick 一次的守卫：仇恨目标若是居民、而它**从来没看见过**这个居民，就清掉仇恨。
     *
     * <p>治的是这种死亡螺旋：玩家在地底打了只怪 → 居民跑来支援（隔着地板）→ 怪被箭打中后
     * `HurtByTargetGoal` 立刻仇恨居民 → 双方谁也够不着谁，互相锁死。
     * 只要它真正看见过这个居民一次（记在 persistentData 里），之后隔着墙也允许继续仇恨。</p>
     */
    private static void onEntityTick(net.neoforged.neoforge.event.tick.EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof net.minecraft.world.entity.Mob mob)
                || mob.level().isClientSide()) {
            return;
        }
        // Modular Golems（软兼容）：任何方向上残留的"傀儡 ↔ 居民"目标都清掉（含玩家强制指派）
        com.worldplayers.compat.modulargolems.ModularGolemsCompat.onEntityTick(mob);
        if (!(mob instanceof net.minecraft.world.entity.monster.Enemy)) {
            return;
        }
        if (!(mob.getTarget() instanceof com.worldplayers.resident.ResidentEntity resident)) {
            return;
        }
        String key = "wp_seen_" + resident.getId();
        if (mob.getSensing().hasLineOfSight(resident)) {
            mob.getPersistentData().putBoolean(key, true);
            return;
        }
        if (!mob.getPersistentData().getBoolean(key)) {
            mob.setTarget(null);
        }
    }

    /**
     * 0.3.4alpha16：居民射出的箭（弓 / 弩的 AbstractArrow）命中时，把目标的受击无敌帧清零。
     *
     * <p>原版 {@code LivingEntity#hurt} 在 {@code invulnerableTime > 10} 且新伤害 ≤ lastHurt 时直接返回 false，
     * 箭会在 {@code AbstractArrow#onHitEntity} 里被弹开（deflect）且不造成伤害 —— 多个居民 / 连续拉弓时
     * 同一目标会连续吃箭，后面的箭就会「命中却被弹开」。这里只对 owner 是居民的箭放行，玩家与怪物之间的箭
     * 仍按原版无敌帧走。</p>
     */
    private static void onLivingIncomingDamage(
            net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        net.minecraft.world.entity.Entity direct = event.getSource().getDirectEntity();
        if (direct instanceof net.minecraft.world.entity.projectile.AbstractArrow arrow
                && arrow.getOwner() instanceof ResidentEntity) {
            event.getEntity().invulnerableTime = 0;
        }
    }

    /**
     * 0.3.4alpha17：居民射出的箭在命中实体前处理。
     * <ul>
     *   <li>命中己方居民（含自己）→ 取消这次碰撞，箭继续飞（不会误伤，也不会被己方盾牌弹开）；</li>
     *   <li>命中其它生物 → 先把目标受击无敌帧清零，保证这次命中正常结算。</li>
     * </ul>
     */
    private static void onProjectileImpact(
            net.neoforged.neoforge.event.entity.ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof net.minecraft.world.entity.projectile.AbstractArrow arrow)
                || arrow.level().isClientSide()
                || !(arrow.getOwner() instanceof ResidentEntity)) {
            return;
        }
        if (!(event.getRayTraceResult() instanceof net.minecraft.world.phys.EntityHitResult hit)) {
            return;
        }
        net.minecraft.world.entity.Entity target = hit.getEntity();
        if (target instanceof ResidentEntity) {
            event.setCanceled(true);
            return;
        }
        if (target instanceof net.minecraft.world.entity.LivingEntity living) {
            living.invulnerableTime = 0;
        }
    }

    /** 敌对生物加入世界时，补上「居民也在仇恨名单里」这个目标（和打玩家同优先级）。 */
    private static void onEntityJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (!(event.getEntity() instanceof net.minecraft.world.entity.Mob mob)
                || !(mob instanceof net.minecraft.world.entity.monster.Enemy)) {
            return;
        }
        // 傀儡永远不进"会主动仇恨居民"的名单（哪怕对方以后某版傀儡实现了 Enemy）
        if (com.worldplayers.compat.modulargolems.ModularGolemsCompat.isGolem(mob)) {
            return;
        }
        com.worldplayers.resident.ResidentHate.attach(mob);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        // 皮肤池：config/worldplayers/skins/，首次运行时把 jar 内自带的 MC 默认玩家皮肤铺进去。
        event.enqueueWork(ResidentSkins::installDefaults);
    }

    private static void onEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(WPEntities.RESIDENT.get(), ResidentEntity.createAttributes().build());
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
            .playToServer(
                ResidentSettingsPayload.TYPE,
                ResidentSettingsPayload.STREAM_CODEC,
                ResidentSettingsPayload::handle)
            .playToServer(
                com.worldplayers.network.PlayerSkinRequestPayload.TYPE,
                com.worldplayers.network.PlayerSkinRequestPayload.STREAM_CODEC,
                com.worldplayers.network.PlayerSkinRequestPayload::handle)
            .playToClient(
                com.worldplayers.network.PlayerSkinPayload.TYPE,
                com.worldplayers.network.PlayerSkinPayload.STREAM_CODEC,
                com.worldplayers.network.PlayerSkinPayload::handle)
            .playToServer(
                com.worldplayers.network.ZoneSavePayload.TYPE,
                com.worldplayers.network.ZoneSavePayload.STREAM_CODEC,
                com.worldplayers.network.ZoneSavePayload::handle)
            .playToClient(
                com.worldplayers.network.ZoneListPayload.TYPE,
                com.worldplayers.network.ZoneListPayload.STREAM_CODEC,
                com.worldplayers.network.ZoneListPayload::handle)
            .playToServer(
                com.worldplayers.network.ZoneDeletePayload.TYPE,
                com.worldplayers.network.ZoneDeletePayload.STREAM_CODEC,
                com.worldplayers.network.ZoneDeletePayload::handle)
            .playToServer(
                com.worldplayers.network.ZoneRenamePayload.TYPE,
                com.worldplayers.network.ZoneRenamePayload.STREAM_CODEC,
                com.worldplayers.network.ZoneRenamePayload::handle)
            // 招募 / 床铺绑定（主人 2026-11-20）
            .playToServer(
                com.worldplayers.network.BedBindPayload.TYPE,
                com.worldplayers.network.BedBindPayload.STREAM_CODEC,
                com.worldplayers.network.BedBindPayload::handle)
            .playToClient(
                com.worldplayers.network.BedBindExitPayload.TYPE,
                com.worldplayers.network.BedBindExitPayload.STREAM_CODEC,
                com.worldplayers.network.BedBindExitPayload::handle)
            .playToClient(
                com.worldplayers.network.ResidentListPayload.TYPE,
                com.worldplayers.network.ResidentListPayload.STREAM_CODEC,
                com.worldplayers.network.ResidentListPayload::handle)
            // 手册成员列表点开只读居民界面（主人 2026-11-20）
            .playToServer(
                com.worldplayers.network.OpenResidentViewPayload.TYPE,
                com.worldplayers.network.OpenResidentViewPayload.STREAM_CODEC,
                com.worldplayers.network.OpenResidentViewPayload::handle)
            // 工作区员工列表（详情页提交）
            .playToServer(
                com.worldplayers.network.ZoneEmployeesPayload.TYPE,
                com.worldplayers.network.ZoneEmployeesPayload.STREAM_CODEC,
                com.worldplayers.network.ZoneEmployeesPayload::handle)
            .playToServer(com.worldplayers.network.ZoneTreePayload.TYPE,
                com.worldplayers.network.ZoneTreePayload.STREAM_CODEC,
                com.worldplayers.network.ZoneTreePayload::handle)
            .playToServer(com.worldplayers.network.ZoneRanchPayload.TYPE,
                com.worldplayers.network.ZoneRanchPayload.STREAM_CODEC,
                com.worldplayers.network.ZoneRanchPayload::handle)
            // 娱乐区域简介（v0.2.17，14 号文档 1.8）：关闭/失焦即整份覆盖
            .playToServer(com.worldplayers.network.ZoneDescriptionPayload.TYPE,
                com.worldplayers.network.ZoneDescriptionPayload.STREAM_CODEC,
                com.worldplayers.network.ZoneDescriptionPayload::handle)
            // 自订区域「工作状态」文字（2026-11-25）：关闭页面即整份覆盖
            .playToServer(com.worldplayers.network.ZoneStatusTextPayload.TYPE,
                com.worldplayers.network.ZoneStatusTextPayload.STREAM_CODEC,
                com.worldplayers.network.ZoneStatusTextPayload::handle)
            // 挖掘 / 填充工程（v0.2.15）：勾叉 / 改方块 + 进度同步
            .playToServer(com.worldplayers.network.ZoneProjectPayload.TYPE,
                com.worldplayers.network.ZoneProjectPayload.STREAM_CODEC,
                com.worldplayers.network.ZoneProjectPayload::handle)
            .playToClient(com.worldplayers.network.ZoneProjectProgressPayload.TYPE,
                com.worldplayers.network.ZoneProjectProgressPayload.STREAM_CODEC,
                com.worldplayers.network.ZoneProjectProgressPayload::handle)
            // 招募消耗数量同步（服务端配置 → 手册悬浮提示）
            .playToClient(
                com.worldplayers.network.RecruitCostPayload.TYPE,
                com.worldplayers.network.RecruitCostPayload.STREAM_CODEC,
                com.worldplayers.network.RecruitCostPayload::handle)
            // 调试棒左键（T3）：客户端 64 格射线命中居民后发包，服务端再判一次
            .playToServer(
                com.worldplayers.network.WandClickPayload.TYPE,
                com.worldplayers.network.WandClickPayload.STREAM_CODEC,
                com.worldplayers.network.WandClickPayload::handle)
            // 路径网（v0.3.1 第一轮）：整张网同步 + 路径笔编辑请求
            .playToClient(
                com.worldplayers.network.PathSyncPayload.TYPE,
                com.worldplayers.network.PathSyncPayload.STREAM_CODEC,
                com.worldplayers.network.PathSyncPayload::handle)
            .playToServer(
                com.worldplayers.network.PathEditPayload.TYPE,
                com.worldplayers.network.PathEditPayload.STREAM_CODEC,
                com.worldplayers.network.PathEditPayload::handle)
            // 0.4 互动 HUD（R2，2026-12-11）：打开 / 状态 / 动作 / 关闭
            .playToClient(
                com.worldplayers.network.ResidentInteractOpenPayload.TYPE,
                com.worldplayers.network.ResidentInteractOpenPayload.STREAM_CODEC,
                com.worldplayers.network.ResidentInteractOpenPayload::handle)
            .playToClient(
                com.worldplayers.network.ResidentInteractStatePayload.TYPE,
                com.worldplayers.network.ResidentInteractStatePayload.STREAM_CODEC,
                com.worldplayers.network.ResidentInteractStatePayload::handle)
            .playToServer(
                com.worldplayers.network.ResidentInteractActionPayload.TYPE,
                com.worldplayers.network.ResidentInteractActionPayload.STREAM_CODEC,
                com.worldplayers.network.ResidentInteractActionPayload::handle)
            .playToServer(
                com.worldplayers.network.ResidentInteractClosePayload.TYPE,
                com.worldplayers.network.ResidentInteractClosePayload.STREAM_CODEC,
                com.worldplayers.network.ResidentInteractClosePayload::handle)
            .playToClient(
                com.worldplayers.network.ResidentInteractForcedClosePayload.TYPE,
                com.worldplayers.network.ResidentInteractForcedClosePayload.STREAM_CODEC,
                com.worldplayers.network.ResidentInteractForcedClosePayload::handle)
            // 基地（基地阶段 1 / 2，0.3.4alpha4）：快照请求 / 快照广播 / 独立工作方块登记
            .playToServer(
                com.worldplayers.network.BaseRequestPayload.TYPE,
                com.worldplayers.network.BaseRequestPayload.STREAM_CODEC,
                com.worldplayers.network.BaseRequestPayload::handle)
            .playToClient(
                com.worldplayers.network.BaseSyncPayload.TYPE,
                com.worldplayers.network.BaseSyncPayload.STREAM_CODEC,
                com.worldplayers.network.BaseSyncPayload::handle)
            .playToServer(
                com.worldplayers.network.BaseRegisterPayload.TYPE,
                com.worldplayers.network.BaseRegisterPayload.STREAM_CODEC,
                com.worldplayers.network.BaseRegisterPayload::handle)
            // 物品允许（阶段 2，2026-12-15 晚）：请求 / 同步 / 保存
            .playToServer(
                com.worldplayers.network.ItemAllowanceRequestPayload.TYPE,
                com.worldplayers.network.ItemAllowanceRequestPayload.STREAM_CODEC,
                com.worldplayers.network.ItemAllowanceRequestPayload::handle)
            .playToClient(
                com.worldplayers.network.ItemAllowanceSyncPayload.TYPE,
                com.worldplayers.network.ItemAllowanceSyncPayload.STREAM_CODEC,
                com.worldplayers.network.ItemAllowanceSyncPayload::handle)
            .playToServer(
                com.worldplayers.network.ItemAllowanceSavePayload.TYPE,
                com.worldplayers.network.ItemAllowanceSavePayload.STREAM_CODEC,
                com.worldplayers.network.ItemAllowanceSavePayload::handle);
    }
}
