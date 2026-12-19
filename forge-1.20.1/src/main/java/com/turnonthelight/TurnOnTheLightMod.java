package com.turnonthelight;

import com.turnonthelight.config.TurnOnTheLightConfig;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(TurnOnTheLightMod.MOD_ID)
public class TurnOnTheLightMod {
    public static final String MOD_ID = "turnonthelight";

    private static void migrateLegacyConfig() {
        try {
            java.nio.file.Path cfgDir = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get();
            java.nio.file.Path oldFile = cfgDir.resolve("roselume-common.toml");
            java.nio.file.Path newFile = cfgDir.resolve("turnonthelight-common.toml");
            if (java.nio.file.Files.isRegularFile(oldFile) && !java.nio.file.Files.exists(newFile)) {
                String content = java.nio.file.Files.readString(oldFile, java.nio.charset.StandardCharsets.UTF_8);
                java.nio.file.Files.writeString(newFile, content, java.nio.charset.StandardCharsets.UTF_8);
                java.nio.file.Files.deleteIfExists(oldFile);
            }
            try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.list(cfgDir)) {
                s.filter(p -> p.getFileName().toString().startsWith("turnonthelight-") && p.getFileName().toString().endsWith(".bak"))
                 .forEach(p -> { try { java.nio.file.Files.deleteIfExists(p); } catch (Exception ignored) {} });
            }
        } catch (Exception ignored) {}
    }

    public TurnOnTheLightMod() {
        migrateLegacyConfig();
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, TurnOnTheLightConfig.COMMON_SPEC, "turnonthelight-common.toml");

        modEventBus.addListener(this::onConfigLoad);
        modEventBus.addListener(this::onConfigReload);
    }

    private void onConfigLoad(final ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == TurnOnTheLightConfig.COMMON_SPEC) {
            TurnOnTheLightConfig.COMMON.refreshCaches();
        }
    }

    private void onConfigReload(final ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == TurnOnTheLightConfig.COMMON_SPEC) {
            TurnOnTheLightConfig.COMMON.refreshCaches();
        }
    }
}