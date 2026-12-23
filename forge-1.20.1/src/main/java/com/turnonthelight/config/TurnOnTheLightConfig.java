package com.turnonthelight.config;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class TurnOnTheLightConfig {
    public static final ForgeConfigSpec COMMON_SPEC;
    public static final Common COMMON;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        COMMON = new Common(builder);
        COMMON_SPEC = builder.build();
    }

    public static class Common {
        public final ForgeConfigSpec.BooleanValue enabled;
        public final ForgeConfigSpec.IntValue lightThreshold;
        public final ForgeConfigSpec.BooleanValue allowLanterns;
        public final ForgeConfigSpec.BooleanValue onlyIndoorsOrUnderground;
        public final ForgeConfigSpec.BooleanValue ignoreWithNightVision;
        public final ForgeConfigSpec.BooleanValue onlySurvivalOrAdventure;
        public final ForgeConfigSpec.BooleanValue moveWholeStack;
        public final ForgeConfigSpec.BooleanValue autoReturnOnLight;
        public final ForgeConfigSpec.BooleanValue placeTorchWhenOffhandBusy;
        public final ForgeConfigSpec.BooleanValue preventOffhandPlacement;
        public final ForgeConfigSpec.BooleanValue playEquipSound;
        public final ForgeConfigSpec.IntValue manualUnequipCooldownMs;
        public final ForgeConfigSpec.IntValue fallbackCheckIntervalMs;
        public final ForgeConfigSpec.ConfigValue<List<? extends String>> allowedTorchItems;

        private volatile Set<Item> cachedItems = Set.of();

        public Common(ForgeConfigSpec.Builder builder) {
            builder.translation("turnonthelight.config.category.general").push("general");

            enabled = builder
                    .comment("Enable or disable Turn on the light! auto-torch equipping.")
                    .translation("turnonthelight.config.enabled")
                    .define("enabled", true);

            lightThreshold = builder
                    .comment("Equip a torch when light level at eye height is at or below this value (0-15).")
                    .translation("turnonthelight.config.lightThreshold")
                    .defineInRange("lightThreshold", 7, 0, 15);

            allowLanterns = builder
                    .comment("Allow lanterns (Lantern & Soul Lantern) to be auto-equipped into offhand.")
                    .translation("turnonthelight.config.allowLanterns")
                    .define("allowLanterns", true);

            onlyIndoorsOrUnderground = builder
                    .comment("Only equip torches indoors or underground (ignore outdoor night).")
                    .translation("turnonthelight.config.onlyIndoorsOrUnderground")
                    .define("onlyIndoorsOrUnderground", false);

            ignoreWithNightVision = builder
                    .comment("Do not auto-equip torches while Night Vision is active.")
                    .translation("turnonthelight.config.ignoreWithNightVision")
                    .define("ignoreWithNightVision", true);

            onlySurvivalOrAdventure = builder
                    .comment("Only activate in Survival and Adventure game modes.")
                    .translation("turnonthelight.config.onlySurvivalOrAdventure")
                    .define("onlySurvivalOrAdventure", true);

            moveWholeStack = builder
                    .comment("Move the entire stack of torches to offhand instead of 1 item.")
                    .translation("turnonthelight.config.moveWholeStack")
                    .define("moveWholeStack", true);

                        autoReturnOnLight = builder
                    .comment("Automatically return auto-equipped torches back to inventory in lit areas.")
                    .translation("turnonthelight.config.autoReturnOnLight")
                    .define("autoReturnOnLight", true);

            placeTorchWhenOffhandBusy = builder
                    .comment("Automatically place a torch at your feet in darkness when offhand is occupied.")
                    .translation("turnonthelight.config.placeTorchWhenOffhandBusy")
                    .define("placeTorchWhenOffhandBusy", true);

            preventOffhandPlacement = builder
                    .comment("Prevent placing torches or lanterns from the offhand slot (use offhand as a handheld light only).")
                    .translation("turnonthelight.config.preventOffhandPlacement")
                    .define("preventOffhandPlacement", true);

            playEquipSound = builder
                    .comment("Play a subtle sound when moving a torch to or from offhand.")
                    .translation("turnonthelight.config.playEquipSound")
                    .define("playEquipSound", true);

            manualUnequipCooldownMs = builder
                    .comment("Cooldown in milliseconds after you manually remove a torch from offhand.")
                    .translation("turnonthelight.config.manualUnequipCooldownMs")
                    .defineInRange("manualUnequipCooldownMs", 4000, 0, 60000);

            fallbackCheckIntervalMs = builder
                    .comment("Interval in milliseconds for background day/night transition checks.")
                    .translation("turnonthelight.config.fallbackCheckIntervalMs")
                    .defineInRange("fallbackCheckIntervalMs", 1000, 0, 10000);

            allowedTorchItems = builder
                    .comment("Registry IDs of light-source items allowed for auto-equipping.")
                    .translation("turnonthelight.config.allowedTorchItems")
                    .defineListAllowEmpty("allowedTorchItems",
                            List.of(
                                    "minecraft:torch",
                                    "minecraft:soul_torch",
                                    "minecraft:redstone_torch",
                                    "minecraft:lantern",
                                    "minecraft:soul_lantern"
                            ),
                            o -> o instanceof String);

            builder.pop();
        }

        public void refreshCaches() {
            Set<Item> resolved = new HashSet<>();
            for (String raw : allowedTorchItems.get()) {
                if (raw == null || raw.isBlank()) continue;
                ResourceLocation id = ResourceLocation.tryParse(raw.trim().toLowerCase(Locale.ROOT));
                if (id == null) continue;
                Item item = ForgeRegistries.ITEMS.getValue(id);
                if (item != null && item != Items.AIR) {
                    resolved.add(item);
                }
            }
            cachedItems = Collections.unmodifiableSet(resolved);
        }

        public boolean isAllowedTorch(Item item) {
            if (item == null || item == Items.AIR) return false;
            if (!allowLanterns.get() && (item == Items.LANTERN || item == Items.SOUL_LANTERN)) {
                return false;
            }
            if (cachedItems.isEmpty() && !allowedTorchItems.get().isEmpty()) {
                refreshCaches();
            }
            return cachedItems.contains(item);
        }
    }
}