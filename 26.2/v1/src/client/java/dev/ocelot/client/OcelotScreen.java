package dev.ocelot.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class OcelotScreen extends Screen {
	private static final int PANEL_WIDTH = 360;
	private static final int PANEL_HEIGHT = 236;

	public OcelotScreen() {
		super(Component.literal("Ocelot Client"));
	}

	@Override
	protected void init() {
		int panelWidth = Math.min(PANEL_WIDTH, this.width - 24);
		int panelLeft = (this.width - panelWidth) / 2;
		int panelTop = (this.height - PANEL_HEIGHT) / 2;
		int cardWidth = (panelWidth - 36) / 2;
		int buttonWidth = cardWidth - 16;

		this.addRenderableWidget(Button.builder(hudLabel(), button -> {
			OcelotClient.toggleHud();
			button.setMessage(hudLabel());
		}).bounds(panelLeft + 20, panelTop + 132, buttonWidth, 20).build());

		this.addRenderableWidget(Button.builder(zoomLabel(), button -> {
			OcelotClient.cycleZoomMultiplier();
			button.setMessage(zoomLabel());
		}).bounds(panelLeft + 32 + cardWidth, panelTop + 132, buttonWidth, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Done"), button -> this.onClose())
				.bounds(this.width / 2 - 60, panelTop + 199, 120, 20)
				.build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		int panelWidth = Math.min(PANEL_WIDTH, this.width - 24);
		int panelLeft = (this.width - panelWidth) / 2;
		int panelTop = (this.height - PANEL_HEIGHT) / 2;
		int cardWidth = (panelWidth - 36) / 2;
		int cardY = panelTop + 74;

		graphics.fillGradient(0, 0, this.width, this.height, 0xE9080D16, 0xEF111A27);
		graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + PANEL_HEIGHT, 0xF0111926);
		graphics.outline(panelLeft, panelTop, panelWidth, PANEL_HEIGHT, 0xFF344458);
		graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + 3, 0xFF59D6C5);

		graphics.text(this.font, "OCELOT CLIENT", panelLeft + 18, panelTop + 19, 0xFFFFFFFF, true);
		graphics.text(this.font, "A calmer view of your game.", panelLeft + 18, panelTop + 39, 0xFF9EADBF, false);
		graphics.text(this.font, "QUICK SETTINGS", panelLeft + 18, panelTop + 61, 0xFF59D6C5, true);

		drawCard(graphics, panelLeft + 12, cardY, cardWidth, 94);
		drawCard(graphics, panelLeft + 24 + cardWidth, cardY, cardWidth, 94);
		graphics.text(this.font, "HUD OVERLAY", panelLeft + 20, cardY + 12, 0xFFEAF2FA, true);
		graphics.text(this.font, "In-game client label", panelLeft + 20, cardY + 31, 0xFF9EADBF, false);
		graphics.text(this.font, "ZOOM", panelLeft + 32 + cardWidth, cardY + 12, 0xFFEAF2FA, true);
		graphics.text(this.font, "Hold C while playing", panelLeft + 32 + cardWidth, cardY + 31, 0xFF9EADBF, false);
		graphics.text(this.font, "C changes the zoom level here.", panelLeft + 18, panelTop + 176, 0xFF7F90A4, false);

		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	private static void drawCard(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
		graphics.fill(x, y, x + width, y + height, 0xFF182333);
		graphics.outline(x, y, width, height, 0xFF2C3B50);
	}

	private static Component hudLabel() {
		return Component.literal(OcelotClient.isHudEnabled() ? "Enabled" : "Disabled");
	}

	private static Component zoomLabel() {
		return Component.literal(OcelotClient.getZoomMultiplier() + "x zoom");
	}
}
