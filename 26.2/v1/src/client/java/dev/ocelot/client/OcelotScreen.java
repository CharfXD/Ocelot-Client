package dev.ocelot.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class OcelotScreen extends Screen {
	public OcelotScreen() {
		super(Component.literal("Ocelot Client"));
	}

	@Override
	protected void init() {
		int centerX = this.width / 2;
		int centerY = this.height / 2;

		this.addRenderableWidget(Button.builder(hudLabel(), button -> {
			OcelotClient.toggleHud();
			button.setMessage(hudLabel());
		}).bounds(centerX - 100, centerY - 10, 200, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> this.onClose())
				.bounds(centerX - 100, centerY + 18, 200, 20)
				.build());
	}

	private static Component hudLabel() {
		return Component.literal("Client HUD: " + (OcelotClient.isHudEnabled() ? "On" : "Off"));
	}
}
