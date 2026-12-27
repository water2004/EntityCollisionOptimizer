package org.edtp.entitycollisionoptimizer.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Position, velocity and noPhysics consumers from the 26.4.1 bytecode audit. Every target uses the same transformer. */
@Pseudo
@Mixin(targets = {
        "net.minecraft.world.entity.item.ItemEntity", "net.minecraft.world.entity.projectile.ShulkerBullet",
        "net.minecraft.world.entity.projectile.arrow.AbstractArrow",
        "net.minecraft.world.entity.AreaEffectCloud", "net.minecraft.world.entity.Display",
        "net.minecraft.world.entity.Interaction", "net.minecraft.world.entity.Marker",
        "net.minecraft.world.entity.OminousItemSpawner",
        "net.minecraft.world.entity.boss.enderdragon.EnderDragon", "net.minecraft.world.entity.decoration.ArmorStand",
        "net.minecraft.world.entity.monster.Vex", "net.minecraft.world.entity.player.Player",
        "carpet.script.utils.EntityTools", "carpet.script.value.EntityValue$2",
        // Fuji widens Entity.position and reads it directly here.
        "mod.fuji.core.auxiliary.minecraft.EntityHelper"
})
public abstract class BodyFieldConsumersMixin {}
