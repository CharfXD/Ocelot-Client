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
	private static boolean hudEnabled = true;
	private static KeyMapping openMenuKey;

	@Override
	public void onInitializeClient() {
		KeyMapping.Category category = KeyMapping.Category.register(id("main"));
		openMenuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.ocelot_client.open_menu",
				InputConstants.Type.KEYSYM,
				InputConstants.KEY_RSHIFT,
				category
		));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openMenuKey.consumeClick()) {
				client.gui.setScreen(new OcelotScreen());
			}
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

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	private static void renderHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft client = Minecraft.getInstance();
		if (!hudEnabled || client.player == null) {
			return;
		}

		graphics.fill(6, 6, 154, 43, 0xB0101520);
		graphics.text(client.font, "OCELOT CLIENT", 12, 12, 0xFFB7E3FF, true);
		graphics.text(client.font, Component.literal("Minecraft 26.2 | Right Shift: settings"), 12, 27, 0xFFE2E8F0, true);
	}
}
