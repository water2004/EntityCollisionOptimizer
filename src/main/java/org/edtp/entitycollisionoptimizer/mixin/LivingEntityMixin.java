package org.edtp.entitycollisionoptimizer.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionAccess;
import org.edtp.entitycollisionoptimizer.collision.entity.PushBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = LivingEntity.class, priority = 1100)
public abstract class LivingEntityMixin {
    @Shadow
    protected abstract void doPush(Entity entity);

    // Own the method outside HEAD injections, without depending on their execution order.
    @WrapMethod(method = "pushEntities")
    private void eco$pushEntities(Operation<Void> original) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!(self.level() instanceof ServerLevel serverLevel)) {
            original.call();
            return;
        }

        PlayerTeam team = self.getTeam();
        Team.CollisionRule rule = team == null ? Team.CollisionRule.ALWAYS : team.getCollisionRule();
        if (rule == Team.CollisionRule.NEVER) return;

        try (PushBatch candidates = CollisionAccess.of(serverLevel).collectPushable(self, team, rule)) {
            int count = candidates.size();
            if (count == 0) return;

            int limit = serverLevel.getGameRules().get(GameRules.MAX_ENTITY_CRAMMING);
            // Vanilla consumes the random draw before checking the number of non-passengers.
            if (limit > 0 && count >= limit && self.getRandom().nextInt(4) == 0
                && candidates.nonPassengerCount() >= limit) {
                self.hurtServer(serverLevel, self.damageSources().cramming(), 6.0F);
            }

            if (candidates.isSingleRun()) {
                candidates.applyPushRun(self, 0, count);
                return;
            }
            for (int index = 0; index < count;) {
                if (!candidates.usesBatchPush(index)) {
                    doPush(candidates.target(index++));
                    continue;
                }
                int end = index + 1;
                while (end < count && candidates.usesBatchPush(end)) end++;
                candidates.applyPushRun(self, index, end);
                index = end;
            }
        }
    }
}
