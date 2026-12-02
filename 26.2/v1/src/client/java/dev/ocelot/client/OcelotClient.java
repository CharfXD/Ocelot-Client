package dev.ocelot.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;

public final class OcelotClient implements ClientModInitializer {
	public static final String MOD_ID = "ocelot_client";
	private static final int[] ZOOM_LEVELS = {2, 4, 8};
	private static boolean hudEnabled = true;
	private static KeyMapping openMenuKey;
	private static KeyMapping zoomKey;
	private static int zoomLevelIndex = 1;
	private static float zoomProgress;

	@Override
	public void onInitializeClient() {
		KeyMapping.Category category = KeyMapping.Category.register(id("main"));
		openMenuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.ocelot_client.open_menu",
				InputConstants.Type.KEYSYM,
				InputConstants.KEY_RSHIFT,
				category
		));
		zoomKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.ocelot_client.zoom",
				InputConstants.Type.KEYSYM,
				InputConstants.KEY_C,
				category
		));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openMenuKey.consumeClick()) {
				client.gui.setScreen(new OcelotScreen());
			}

			boolean zoomRequested = zoomKey.isDown() && client.player != null && client.gui.screen() == null;
			zoomProgress = Math.clamp(zoomProgress + (zoomRequested ? 0.2F : -0.2F), 0.0F, 1.0F);
		});

		HudElementRegistry.attachElementBefore(
				VanillaHudElements.CHAT,
				id("brand"),
				OcelotClient::renderHud
		);
	}

	public static boolean isHudEnabled() {
		return hudEnabled;
	}

	public static boolean toggleHud() {
		hudEnabled = !hudEnabled;
		return hudEnabled;
	}

	public static int getZoomMultiplier() {
		return ZOOM_LEVELS[zoomLevelIndex];
	}

	public static int cycleZoomMultiplier() {
		zoomLevelIndex = (zoomLevelIndex + 1) % ZOOM_LEVELS.length;
		return getZoomMultiplier();
	}

	public static float applyZoom(float fov) {
		if (zoomProgress == 0) {
			return fov;
		}

		double halfFovRadians = Math.toRadians(fov) / 2.0;
		double zoomedHalfFov = Math.atan(Math.tan(halfFovRadians) / getZoomMultiplier());
		double zoomedFov = Math.toDegrees(zoomedHalfFov * 2.0);
		return (float) (fov + (zoomedFov - fov) * zoomProgress);
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	private static void renderHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft client = Minecraft.getInstance();
		if (!hudEnabled || client.player == null) {
			return;
		}

		graphics.fill(8, 8, 178, 53, 0xD90B111B);
		graphics.fill(8, 8, 10, 53, 0xFF59D6C5);
		graphics.text(client.font, "OCELOT CLIENT", 18, 15, 0xFFFFFFFF, true);
		graphics.text(client.font, Component.literal("26.2  |  SHIFT  Menu  |  C  Zoom"), 18, 32, 0xFF9EADBF, true);
	}
}
