package com.turnonthelight.server;

import com.turnonthelight.TurnOnTheLightMod;
import com.turnonthelight.config.TurnOnTheLightConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.living.LivingEquipmentChangeEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Mod.EventBusSubscriber(modid = TurnOnTheLightMod.MOD_ID)
public class DarknessTorchHandler {

    private static volatile int serverSessionId = 0;
    private static volatile int lastObservedTick = -1;
    private static volatile long lastTickAdvanceMs = 0L;

    private static final Map<UUID, Long> MANUAL_ACTION_COOLDOWN_UNTIL_MS = new ConcurrentHashMap<>();
    private static final Set<UUID> SKIP_NEXT_EQUIPMENT_EVENT = ConcurrentHashMap.newKeySet();

    private static boolean isServerPaused(MinecraftServer server) {
        if (server == null || !server.isRunning()) return true;
        if (server.isDedicatedServer() || server.isPublished()) return false;
        int curTick = server.getTickCount();
        long now = System.currentTimeMillis();
        if (curTick != lastObservedTick) {
            lastObservedTick = curTick;
            lastTickAdvanceMs = now;
            return false;
        }
        return (now - lastTickAdvanceMs) > 150L;
    }

    private static void syncInventoryToClient(ServerPlayer player) {
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastFullState();
        player.inventoryMenu.sendAllDataToRemote();
        if (player.containerMenu != player.inventoryMenu) {
            player.containerMenu.broadcastFullState();
            player.containerMenu.sendAllDataToRemote();
        }
    }

    public static void evaluatePlayer(ServerPlayer player) {
        if (player == null || player.level().isClientSide()) return;
        if (!TurnOnTheLightConfig.COMMON.enabled.get()) return;
        if (!player.isAlive() || player.isDeadOrDying()) return;

        if (TurnOnTheLightConfig.COMMON.onlySurvivalOrAdventure.get() && (player.isCreative() || player.isSpectator())) {
            return;
        }

        UUID uuid = player.getUUID();
        long now = System.currentTimeMillis();
        if (now < MANUAL_ACTION_COOLDOWN_UNTIL_MS.getOrDefault(uuid, 0L)) {
            return;
        }

        ItemStack offhand = player.getOffhandItem();

        if (!offhand.isEmpty()) {
            if (TurnOnTheLightConfig.COMMON.autoReturnOnLight.get()
                    && TurnOnTheLightConfig.COMMON.isAllowedTorch(offhand.getItem())
                    && !isPlayerInDarkness(player)) {
                tryReturnTorchToInventory(player);
            }
            return;
        }

        if (!isPlayerInDarkness(player)) {
            return;
        }

        tryEquipTorchFromInventory(player);
    }

    private static boolean isPlayerInDarkness(ServerPlayer player) {
        if (TurnOnTheLightConfig.COMMON.ignoreWithNightVision.get() && player.hasEffect(MobEffects.NIGHT_VISION)) {
            return false;
        }

        ServerLevel level = player.serverLevel();
        BlockPos eyePos = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        int threshold = TurnOnTheLightConfig.COMMON.lightThreshold.get();

        if (TurnOnTheLightConfig.COMMON.onlyIndoorsOrUnderground.get()) {
            boolean canBeDark = !level.dimensionType().hasCeiling() && !level.dimensionType().hasFixedTime();
            if (!canBeDark) return false;
            return level.getBrightness(LightLayer.BLOCK, eyePos) <= threshold
                    && level.getBrightness(LightLayer.SKY, eyePos) <= threshold;
        }

        if (level.getMaxLocalRawBrightness(eyePos) <= threshold) {
            return true;
        }
        return level.isNight() && level.getBrightness(LightLayer.BLOCK, eyePos) <= threshold;
    }

    private static void tryEquipTorchFromInventory(ServerPlayer player) {
        Inventory inv = player.getInventory();
        int foundSlot = -1;

        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack stack = inv.items.get(i);
            if (!stack.isEmpty() && TurnOnTheLightConfig.COMMON.isAllowedTorch(stack.getItem())) {
                foundSlot = i;
                break;
            }
        }

        if (foundSlot < 0) return;

        ItemStack sourceStack = inv.items.get(foundSlot);
        if (sourceStack.isEmpty()) return;

        UUID uuid = player.getUUID();
        ItemStack toEquip;
        if (TurnOnTheLightConfig.COMMON.moveWholeStack.get() || sourceStack.getCount() == 1) {
            toEquip = sourceStack.copy();
            inv.items.set(foundSlot, ItemStack.EMPTY);
        } else {
            toEquip = sourceStack.split(1);
        }

        SKIP_NEXT_EQUIPMENT_EVENT.add(uuid);
        player.setItemInHand(InteractionHand.OFF_HAND, toEquip);
        syncInventoryToClient(player);

        if (TurnOnTheLightConfig.COMMON.playEquipSound.get()) {
            player.serverLevel().playSound(
                    null,
                    player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ARMOR_EQUIP_GENERIC,
                    SoundSource.PLAYERS,
                    0.45f,
                    1.15f
            );
        }
    }

    private static void tryReturnTorchToInventory(ServerPlayer player) {
        ItemStack offhand = player.getOffhandItem();
        if (offhand.isEmpty()) return;

        UUID uuid = player.getUUID();
        ItemStack toReturn = offhand.copy();
        SKIP_NEXT_EQUIPMENT_EVENT.add(uuid);
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        player.getInventory().placeItemBackInInventory(toReturn);
        syncInventoryToClient(player);

        if (TurnOnTheLightConfig.COMMON.playEquipSound.get()) {
            player.serverLevel().playSound(
                    null,
                    player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ARMOR_EQUIP_GENERIC,
                    SoundSource.PLAYERS,
                    0.35f,
                    0.9f
            );
        }
    }
    @SubscribeEvent
    public static void onEnteringSection(EntityEvent.EnteringSection event) {
        if (!event.didChunkChange() && event.getOldPos().y() == event.getNewPos().y()) return;
        if (event.getEntity() instanceof ServerPlayer player) {
            evaluatePlayer(player);
        }
    }

        @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.OFF_HAND) return;
        if (!TurnOnTheLightConfig.COMMON.enabled.get() || !TurnOnTheLightConfig.COMMON.preventOffhandPlacement.get()) return;

        ItemStack offhand = event.getItemStack();
        if (!offhand.isEmpty() && TurnOnTheLightConfig.COMMON.isAllowedTorch(offhand.getItem())) {
            event.setUseItem(Event.Result.DENY);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled()) return;
        if (event.getLevel() instanceof ServerLevel level) {
            evaluateNearbyPlayers(level, event.getPos());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled()) return;
        if (event.getLevel() instanceof ServerLevel level) {
            evaluateNearbyPlayers(level, event.getPos());
        }
    }

    private static void evaluateNearbyPlayers(ServerLevel level, BlockPos pos) {
        if (!TurnOnTheLightConfig.COMMON.enabled.get()) return;
        double maxDistSq = 100.0;
        for (ServerPlayer player : level.players()) {
            ItemStack offhand = player.getOffhandItem();
            if (!offhand.isEmpty() && (!TurnOnTheLightConfig.COMMON.autoReturnOnLight.get() || !TurnOnTheLightConfig.COMMON.isAllowedTorch(offhand.getItem()))) {
                continue;
            }
            if (player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= maxDistSq) {
                evaluatePlayer(player);
            }
        }
    }

    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (event.getSlot() != EquipmentSlot.OFFHAND) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        UUID uuid = player.getUUID();
        if (SKIP_NEXT_EQUIPMENT_EVENT.remove(uuid)) {
            return;
        }

        ItemStack from = event.getFrom();
        ItemStack to = event.getTo();

        boolean fromTorch = !from.isEmpty() && TurnOnTheLightConfig.COMMON.isAllowedTorch(from.getItem());
        boolean toTorch = !to.isEmpty() && TurnOnTheLightConfig.COMMON.isAllowedTorch(to.getItem());

        if (fromTorch || toTorch) {
            int cdMs = TurnOnTheLightConfig.COMMON.manualUnequipCooldownMs.get();
            if (cdMs > 0) {
                MANUAL_ACTION_COOLDOWN_UNTIL_MS.put(uuid, System.currentTimeMillis() + cdMs);
            }
            return;
        }

        if (to.isEmpty()) {
            MinecraftServer server = player.getServer();
            if (server != null) {
                server.execute(() -> {
                    ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                    if (sp != null) evaluatePlayer(sp);
                });
            }
        }
    }

    @SubscribeEvent
    public static void onItemPickup(EntityItemPickupEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack picked = event.getItem().getItem();
        if (picked.isEmpty() || !TurnOnTheLightConfig.COMMON.isAllowedTorch(picked.getItem())) return;

        MinecraftServer server = player.getServer();
        if (server != null) {
            UUID uuid = player.getUUID();
            server.execute(() -> {
                ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) evaluatePlayer(sp);
            });
        }
    }

    @SubscribeEvent
    public static void onEffectRemoved(MobEffectEvent.Remove event) {
        if (event.getEffect() == MobEffects.NIGHT_VISION && event.getEntity() instanceof ServerPlayer player) {
            MinecraftServer server = player.getServer();
            if (server != null) {
                UUID uuid = player.getUUID();
                server.execute(() -> {
                    ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                    if (sp != null) evaluatePlayer(sp);
                });
            }
        }
    }

    @SubscribeEvent
    public static void onEffectExpired(MobEffectEvent.Expired event) {
        if (event.getEffectInstance() != null
                && event.getEffectInstance().getEffect() == MobEffects.NIGHT_VISION
                && event.getEntity() instanceof ServerPlayer player) {
            evaluatePlayer(player);
        }
    }

    @SubscribeEvent
    public static void onEffectAdded(MobEffectEvent.Added event) {
        if (event.getEffectInstance() != null
                && event.getEffectInstance().getEffect() == MobEffects.NIGHT_VISION
                && event.getEntity() instanceof ServerPlayer player) {
            evaluatePlayer(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            evaluatePlayer(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            UUID uuid = player.getUUID();
            MANUAL_ACTION_COOLDOWN_UNTIL_MS.remove(uuid);
            SKIP_NEXT_EQUIPMENT_EVENT.remove(uuid);
            evaluatePlayer(player);
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            evaluatePlayer(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID uuid = event.getEntity().getUUID();
        MANUAL_ACTION_COOLDOWN_UNTIL_MS.remove(uuid);
        SKIP_NEXT_EQUIPMENT_EVENT.remove(uuid);
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            for (ServerPlayer player : level.players()) {
                UUID uuid = player.getUUID();
                MANUAL_ACTION_COOLDOWN_UNTIL_MS.remove(uuid);
                SKIP_NEXT_EQUIPMENT_EVENT.remove(uuid);
            }
        }
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        int session = ++serverSessionId;
        scheduleFallbackLoop(server, session);
    }

    private static void scheduleFallbackLoop(MinecraftServer server, int session) {
        if (server == null || !server.isRunning() || serverSessionId != session) return;

        int intervalMs = TurnOnTheLightConfig.COMMON.fallbackCheckIntervalMs.get();
        long delayMs = intervalMs > 0 ? intervalMs : 2000L;

        CompletableFuture.runAsync(() -> {
            if (!server.isRunning() || serverSessionId != session) return;
            if (!isServerPaused(server) && TurnOnTheLightConfig.COMMON.enabled.get() && TurnOnTheLightConfig.COMMON.fallbackCheckIntervalMs.get() > 0) {
                for (ServerLevel level : server.getAllLevels()) {
                    if (level.players().isEmpty()) continue;
                    for (ServerPlayer player : level.players()) {
                        ItemStack offhand = player.getOffhandItem();
                        if (offhand.isEmpty() || (TurnOnTheLightConfig.COMMON.autoReturnOnLight.get() && TurnOnTheLightConfig.COMMON.isAllowedTorch(offhand.getItem()))) {
                            evaluatePlayer(player);
                        }
                    }
                }
            }
            scheduleFallbackLoop(server, session);
        }, CompletableFuture.delayedExecutor(delayMs, TimeUnit.MILLISECONDS, server));
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        serverSessionId++;
        MANUAL_ACTION_COOLDOWN_UNTIL_MS.clear();
        SKIP_NEXT_EQUIPMENT_EVENT.clear();
    }
}