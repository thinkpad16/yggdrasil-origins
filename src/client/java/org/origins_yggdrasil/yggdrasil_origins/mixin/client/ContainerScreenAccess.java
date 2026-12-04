package org.origins_yggdrasil.yggdrasil_origins.mixin.client;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where a container screen's panel is: the recipe book moves it, so a button beside it asks each frame. */
@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenAccess {

    @Accessor("leftPos")
    int yggdrasil$leftPos();

    @Accessor("topPos")
    int yggdrasil$topPos();
}
