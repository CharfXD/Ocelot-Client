package dev.ocelot.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import dev.ocelot.client.OcelotClient;

@Mixin(value = Camera.class, remap = false)
public abstract class CameraZoomMixin {
	@ModifyReturnValue(method = "calculateFov", at = @At(value = "RETURN", remap = false), remap = false)
	private float ocelot$applyZoom(float fov) {
		return OcelotClient.applyZoom(fov);
	}
}
