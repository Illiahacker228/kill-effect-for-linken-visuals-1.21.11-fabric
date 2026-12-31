package dev.polygonys.killeffect;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class KillEffectClient implements ClientModInitializer {
    public static Config config;

    private static final long REMEMBER_HIT = 5_000_000_000L; // 5 секунд после твоего удара
    private static final Map<AbstractClientPlayerEntity, Hit> hits = new HashMap<>();
    private static final List<Corpse> corpses = new ArrayList<>();
    private static ClientWorld lastWorld;

    /** Когда ударил и с какой стороны. */
    private record Hit(long time, Vec3d direction) {
    }

    @Override
    public void onInitializeClient() {
        config = Config.load();

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (player == MinecraftClient.getInstance().player && entity instanceof AbstractClientPlayerEntity victim) {
                Vec3d from = player.getLerpedPos(1f);
                Vec3d to = victim.getLerpedPos(1f);
                hits.put(victim, new Hit(System.nanoTime(), new Vec3d(to.x - from.x, 0, to.z - from.z)));
            }
            return ActionResult.PASS;
        });

        ClientTickEvents.END_CLIENT_TICK.register(KillEffectClient::tick);
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            for (Corpse corpse : corpses) corpse.render(context);
        });
    }

    private static void tick(MinecraftClient client) {
        if (client.world != lastWorld) {
            lastWorld = client.world;
            hits.clear();
            corpses.clear();
        }
        if (client.world == null || client.player == null) return;

        long now = System.nanoTime();
        Iterator<Map.Entry<AbstractClientPlayerEntity, Hit>> it = hits.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<AbstractClientPlayerEntity, Hit> hit = it.next();
            AbstractClientPlayerEntity victim = hit.getKey();
            if (now - hit.getValue().time() > REMEMBER_HIT) {
                it.remove();
            } else if (victim.isDead()) {
                if (config.enabled) corpses.add(Corpse.of(client, victim, hit.getValue().direction()));
                it.remove();
            }
        }
        corpses.removeIf(Corpse::finished);
    }

    /** Показать эффект на копии себя, чтобы проверить без убийства. */
    public static void preview(MinecraftClient client) {
        if (client.world != null && client.player != null) corpses.add(Corpse.preview(client));
    }

    public static boolean isHidden(Entity entity) {
        for (Corpse corpse : corpses) {
            if (corpse.hides(entity)) return true;
        }
        return false;
    }
}
