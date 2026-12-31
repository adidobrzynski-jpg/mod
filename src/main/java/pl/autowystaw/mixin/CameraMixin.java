package pl.autowystaw.mixin;

import net.minecraft.client.render.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
import pl.autowystaw.MultiMods;

@Mixin(Camera.class)
public class CameraMixin {
    @ModifyArgs(method = "update", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/Camera;setRotation(FF)V"))
    private void multimods$rotation(Args args) {
        if (MultiMods.freeLook) {
            args.set(0, MultiMods.camYaw);
            args.set(1, MultiMods.camPitch);
        }
    }

    @ModifyVariable(method = "clipToSpace", at = @At("HEAD"), argsOnly = true)
    private float multimods$distance(float value) {
        return MultiMods.freeLook ? MultiMods.distance : value;
    }
}
