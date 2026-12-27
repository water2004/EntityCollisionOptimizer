package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.gamerules.GameRules;
import org.edtp.entitycollisionoptimizer.gametest.mixin.LivingEntityTestInvoker;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Supplier;

/** Reference implementations of vanilla collision algorithms for parity tests. */
public final class VanillaReference {
    // Only unit-test mixins consult this scope. Nested callbacks inherit the reference traversal.
    private static final ScopedValue<Boolean> ACTIVE = ScopedValue.newInstance();
    private static final Method PUSH_ENTITIES = pushEntitiesMethod();

    private VanillaReference() {
    }

    public static boolean active() { return ACTIVE.isBound(); }

    public static void assertOutsideReference(String path) {
        if (active()) throw new AssertionError("Vanilla reference entered ECO " + path);
    }

    static <T> T call(Supplier<T> action) {
        return active() ? action.get() : ScopedValue.where(ACTIVE, true).call(action::get);
    }

    static void run(Runnable action) {
        ScopedValue.where(ACTIVE, true).run(action);
    }

    static List<Entity> pushableEntities(LivingEntity source) {
        // Pass a plain predicate so Lithium cannot route its marker to ECO's pushable adapter.
        return call(() -> {
            var predicate = EntitySelector.pushableBy(source);
            return source.level().getEntities(source, source.getBoundingBox(), predicate::test);
        });
    }

    static void pushEntities(LivingEntity source) {
        run(() -> pushLivingEntity(source));
    }

    /** LivingEntity's method body, including virtual dispatch to doPush. */
    public static void pushLivingEntity(LivingEntity source) {
        var list = pushableEntities(source);
        if (list.isEmpty()) {
            return;
        }

        ServerLevel level = (ServerLevel) source.level();
        int maxCramming = level.getGameRules().get(GameRules.MAX_ENTITY_CRAMMING);
        if (maxCramming > 0
                && list.size() > maxCramming - 1
                && source.getRandom().nextInt(4) == 0) {
            int nonPassengers = 0;
            for (Entity entity : list) {
                if (!entity.isPassenger()) {
                    nonPassengers++;
                }
            }
            if (nonPassengers > maxCramming - 1) {
                source.hurtServer(level, source.damageSources().cramming(), 6.0F);
            }
        }

        for (Entity entity : list) {
            ((LivingEntityTestInvoker) source).eco$invokeDoPush(entity);
        }
    }

    /**
     * Invokes pushEntities with ordinary virtual dispatch. This matters for
     * vanilla subclasses such as ArmorStand and Bat which replace the method;
     * a Mixin @Invoker declared on LivingEntity calls the LivingEntity body.
     */
    static void dispatchPushEntities(LivingEntity source) {
        try {
            PUSH_ENTITIES.invoke(source);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Cannot access LivingEntity.pushEntities", failure);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtimeFailure) throw runtimeFailure;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("LivingEntity.pushEntities failed", cause);
        }
    }

    private static Method pushEntitiesMethod() {
        try {
            Method method = LivingEntity.class.getDeclaredMethod("pushEntities");
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }
}
