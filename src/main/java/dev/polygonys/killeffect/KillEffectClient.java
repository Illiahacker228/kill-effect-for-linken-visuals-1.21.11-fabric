package dev.polygonys.killeffect;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.SkinTextures;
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

    /** Кого ударил: когда, с какой стороны и где его видели в последний раз. */
    private static final class Hit {
        long time;
        Vec3d direction;
        SkinTextures skin; // запоминаем сразу: после выхода игрока скин уже не получить
        Vec3d pos;
        float yaw;
    }

    @Override
    public void onInitializeClient() {
        config = Config.load();

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (player == MinecraftClient.getInstance().player && entity instanceof AbstractClientPlayerEntity victim) {
                Vec3d from = player.getLerpedPos(1f);
                Hit hit = new Hit();
                hit.time = System.nanoTime();
                hit.pos = victim.getLerpedPos(1f);
                hit.yaw = victim.bodyYaw;
                hit.skin = victim.getSkin();
                hit.direction = new Vec3d(hit.pos.x - from.x, 0, hit.pos.z - from.z);
                hits.put(victim, hit);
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

        if (client.player.isDead()) hits.clear();

        long now = System.nanoTime();
        Iterator<Map.Entry<AbstractClientPlayerEntity, Hit>> it = hits.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<AbstractClientPlayerEntity, Hit> entry = it.next();
            AbstractClientPlayerEntity victim = entry.getKey();
            Hit hit = entry.getValue();
            long age = now - hit.time;
            if (age > REMEMBER_HIT) {
                it.remove();
            } else if (defeated(client, victim, hit, age / 1e9)) {
                if (config.enabled) {
                    corpses.add(Corpse.of(client, victim, hit.skin, hit.pos, hit.yaw, hit.direction));
                }
                it.remove();
            } else {
                hit.pos = victim.getLerpedPos(1f);
                hit.yaw = victim.bodyYaw;
            }
        }
        corpses.removeIf(Corpse::finished);
    }

    /** Умер по-настоящему или (на PvP-серверах) просто пропал после твоего удара. */
    private static boolean defeated(MinecraftClient client, AbstractClientPlayerEntity victim, Hit hit, double seconds) {
        if (victim.isDead()) return true;
        if (!config.pvpMode) return false;

        boolean present = !victim.isRemoved() && client.world.getEntityById(victim.getId()) == victim;
        if (!present) {
            // сервер убрал игрока; далёких не считаем, они могли просто выйти из прорисовки
            return seconds < 3 && client.player.getLerpedPos(1f).squaredDistanceTo(hit.pos) < 100;
        }
        if (victim.isSpectator()) return seconds < 3;
        if (victim.isInvisible()) return seconds < 0.75;
        // телепортировали в лобби или на точку возрождения
        return seconds < 1 && victim.getLerpedPos(1f).squaredDistanceTo(hit.pos) > 36;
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
