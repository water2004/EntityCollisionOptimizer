package org.edtp.entitycollisionoptimizer.mixin;

import net.minecraft.server.ServerScoreboard;
import net.minecraft.world.scores.Scoreboard;
import org.edtp.entitycollisionoptimizer.collision.CollisionTeams;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.atomic.AtomicLong;

@Mixin(Scoreboard.class)
public abstract class ScoreboardMixin implements CollisionTeams {
    @Unique private final AtomicLong eco$teamRevision = new AtomicLong();

    @Override public long eco$teamRevision() { return eco$teamRevision.get(); }
    @Override public void eco$invalidateTeams() { eco$teamRevision.incrementAndGet(); }

    @Inject(method = "addPlayerToTeam", at = @At("RETURN"))
    private void eco$onTeamJoined(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerScoreboard && cir.getReturnValueZ()) {
            eco$invalidateTeams();
        }
    }

    // The single-argument removePlayerFromTeam delegates to this overload on success.
    @Inject(
        method = {"removePlayerFromTeam(Ljava/lang/String;Lnet/minecraft/world/scores/PlayerTeam;)V",
            "removePlayerTeam"},
        at = @At("RETURN")
    )
    private void eco$onTeamRemoved(CallbackInfo ci) {
        if ((Object) this instanceof ServerScoreboard) eco$invalidateTeams();
    }
}
