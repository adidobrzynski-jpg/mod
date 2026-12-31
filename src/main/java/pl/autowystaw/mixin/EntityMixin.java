package pl.autowystaw.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pl.autowystaw.MultiMods;

@Mixin(Entity.class)
public class EntityMixin {
    // W trybie 360 mysz obraca kamerę, a nie postać
    @Inject(method = "changeLookDirection", at = @At("HEAD"), cancellable = true)
    private void multimods$look(double dx, double dy, CallbackInfo ci) {
        if (MultiMods.freeLook && (Object) this == MinecraftClient.getInstance().player) {
            MultiMods.camYaw += (float) dx * 0.15F;
            MultiMods.camPitch = MathHelper.clamp(MultiMods.camPitch + (float) dy * 0.15F, -90, 90);
            ci.cancel();
        }
    }
}
