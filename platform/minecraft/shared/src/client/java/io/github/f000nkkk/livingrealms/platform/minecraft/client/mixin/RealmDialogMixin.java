package io.github.f000nkkk.livingrealms.platform.minecraft.client.mixin;

import io.github.f000nkkk.livingrealms.platform.minecraft.client.ui.dialog.RealmDialogScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.dialog.DialogConnectionAccess;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.core.Holder;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
abstract class RealmDialogMixin {
    @Shadow @Final protected Minecraft minecraft;

    @Inject(method = "showDialog(Lnet/minecraft/core/Holder;Lnet/minecraft/client/gui/screens/dialog/DialogConnectionAccess;"
            + "Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"), cancellable = true)
    private void livingrealms$show(Holder<Dialog> packet, DialogConnectionAccess access, Screen previous, CallbackInfo callback) {
        if (RealmDialogScreen.isNameReceipt(packet.value())) {
            if (minecraft.gui.screen() instanceof RealmDialogScreen realm) realm.acceptNameReceipt(packet.value());
            callback.cancel();
            return;
        }
        if (packet.value() instanceof MultiActionDialog dialog && RealmDialogScreen.handles(dialog)) {
            minecraft.gui.setScreen(previous instanceof RealmDialogScreen realm
                    ? realm.follow(dialog, access) : new RealmDialogScreen(dialog, previous, access));
            callback.cancel();
        }
    }

    @Inject(method = "clearDialog", at = @At("HEAD"), cancellable = true)
    private void livingrealms$clear(CallbackInfo callback) {
        if (minecraft.gui.screen() instanceof RealmDialogScreen dialog) {
            minecraft.gui.setScreen(dialog.previousScreen());
            callback.cancel();
        }
    }
}
