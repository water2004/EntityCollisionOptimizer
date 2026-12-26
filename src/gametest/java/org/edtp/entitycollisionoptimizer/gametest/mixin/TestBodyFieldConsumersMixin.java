package org.edtp.entitycollisionoptimizer.gametest.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Keep independent test code's ordinary field expressions; apply the same public-field boundary. */
@Mixin(targets = {
        "org.edtp.entitycollisionoptimizer.gametest.CollisionDispatchParity",
        "org.edtp.entitycollisionoptimizer.gametest.PushStateParity",
        "org.edtp.entitycollisionoptimizer.collision.entity.MovementPublicationChecks",
        "org.edtp.entitycollisionoptimizer.gametest.PushRunParity"
})
public abstract class TestBodyFieldConsumersMixin {}
