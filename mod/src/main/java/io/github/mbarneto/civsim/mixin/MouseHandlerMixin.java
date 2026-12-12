package io.github.mbarneto.civsim.mixin;

import io.github.mbarneto.civsim.scenario.client.ScenarioMouseCapture;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
    private void civsim$leaveMouseFreeInScenario(CallbackInfo callback) {
        if (!ScenarioMouseCapture.mayGrabMouse()) {
            callback.cancel();
        }
    }
}
