package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Method overrides determine which shortcuts are valid for every instance of an entity class. */
record CollisionBehavior(boolean derivedTeam, boolean potentialHardCollider, boolean checksOnlyHardColliders,
    boolean batchPushSource, boolean batchPushTarget) {

    private static final ClassValue<CollisionBehavior> BY_CLASS = new ClassValue<>() {
        @Override
        protected CollisionBehavior computeValue(Class<?> type) {
            try {
                boolean derivedTeam = type.getMethod("getTeam").getDeclaringClass() != Entity.class;
                boolean hard = type.getMethod("canBeCollidedWith", Entity.class).getDeclaringClass() != Entity.class;
                boolean hardOnly = type.getMethod("canCollideWith", Entity.class).getDeclaringClass() == Entity.class;
                boolean vanillaVelocity = type.getMethod("push", double.class, double.class, double.class)
                    .getDeclaringClass() == Entity.class
                    && type.getMethod("addDeltaMovement", double.class, double.class, double.class)
                        .getDeclaringClass() == Entity.class
                    && type.getMethod("addDeltaMovement", Vec3.class).getDeclaringClass() == Entity.class
                    && type.getMethod("getDeltaMovement").getDeclaringClass() == Entity.class
                    && type.getMethod("setDeltaMovement", Vec3.class).getDeclaringClass() == Entity.class;
                Class<?> push = type.getMethod("push", Entity.class).getDeclaringClass();
                // The batch reproduces LivingEntity.push's sleeping guard as well as Entity.push.
                return new CollisionBehavior(derivedTeam, hard, hardOnly,
                    vanillaVelocity && inheritsDoPush(type),
                    vanillaVelocity && (push == Entity.class || push == LivingEntity.class));
            } catch (NoSuchMethodException failure) {
                throw new IllegalStateException("Cannot inspect collision methods on " + type.getName(), failure);
            }
        }
    };

    static CollisionBehavior of(Entity entity) {
        return BY_CLASS.get(entity.getClass());
    }

    int memberFlags() {
        return (derivedTeam ? SectionMembers.DERIVED_TEAM : 0)
                | (potentialHardCollider ? SectionMembers.HARD : 0)
                | (batchPushTarget ? SectionMembers.BATCH_PUSH : 0);
    }

    // doPush is protected. An override on any intermediate superclass needs live dispatch.
    private static boolean inheritsDoPush(Class<?> type) {
        if (!LivingEntity.class.isAssignableFrom(type)) return false;
        for (; type != LivingEntity.class; type = type.getSuperclass()) {
            try {
                type.getDeclaredMethod("doPush", Entity.class);
                return false;
            } catch (NoSuchMethodException inherited) {
                // Continue up the hierarchy.
            }
        }
        return true;
    }
}
