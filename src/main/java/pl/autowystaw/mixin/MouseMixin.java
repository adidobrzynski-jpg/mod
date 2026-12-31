package pl.autowystaw.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pl.autowystaw.MultiMods;

@Mixin(Mouse.class)
public class MouseMixin {
    // Kółko myszy: przybliżanie i oddalanie kamery 360
    @Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
    private void multimods$scroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (MultiMods.freeLook && MinecraftClient.getInstance().currentScreen == null) {
            MultiMods.distance = MathHelper.clamp(MultiMods.distance - (float) vertical * 0.5F, 2, 20);
            ci.cancel();
        }
    }
}
