package blackhole;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class BlackHole {
    private static final List<BlackHole> ACTIVE = new ArrayList<>();
    private static final int CUBES = 6;
    private static final DustParticleOptions ORANGE = new DustParticleOptions(0xFF8A1E, 3f);
    private static final DustParticleOptions GOLD = new DustParticleOptions(0xFFE08A, 2f);
    private static final DustParticleOptions PURPLE = new DustParticleOptions(0x9B30FF, 3f);
    private static final DustParticleOptions CYAN = new DustParticleOptions(0x40E0FF, 2f);
    private static final DustParticleOptions BLACK = new DustParticleOptions(0x000000, 4f);

    private final ServerLevel level;
    private final UUID caster;
    private final Vec3 direction;
    private final String id = "bh" + UUID.randomUUID().toString().substring(0, 8);
    private final int maxRadius = BlackHoleMod.radius;
    private final List<FallingBlockEntity> debris = new ArrayList<>();
    private Vec3 center;
    private int age;
    private int feastStart = -1;
    private int next;
    private BlockPos anchor;
    private List<int[]> offsets; // {x, y, z, distance squared}, nearest first

    private BlackHole(ServerLevel level, ServerPlayer player) {
        this.level = level;
        this.caster = player.getUUID();
        this.direction = player.getLookAngle();
        this.center = player.getEyePosition().add(direction.scale(8));
    }

    static boolean cast(ServerLevel level, ServerPlayer player) {
        if (!ACTIVE.isEmpty()) return false; // one at a time keeps the server alive
        BlackHole hole = new BlackHole(level, player);
        ACTIVE.add(hole);
        hole.spawnCore();
        hole.sound(SoundEvents.END_PORTAL_SPAWN, 4f, 0.5f);
        hole.sound(SoundEvents.WITHER_SPAWN, 3f, 0.6f);
        return true;
    }

    static void tickAll() {
        ACTIVE.removeIf(hole -> !hole.tick());
    }

    static void stopAll() {
        ACTIVE.forEach(BlackHole::cleanUp);
        ACTIVE.clear();
    }

    /** Returns false when finished. */
    private boolean tick() {
        age++;
        double size;
        if (feastStart < 0) { // flying: grows and carves a tunnel
            size = Math.min(3.5, 1 + age * 0.06);
            center = center.add(direction.scale(0.8));
            eatSphere(size + 3);
            if (age >= 80) startFeast();
        } else {
            int t = age - feastStart;
            double reach = Math.min(maxRadius, 8 + t * 0.12);
            size = 3.5 + reach * 0.1;
            feast(reach);
            if (t % 25 == 0) sound(SoundEvents.WARDEN_HEARTBEAT, 6f, 0.5f);
            if (t % 60 == 0) sound(SoundEvents.PORTAL_AMBIENT, 4f, 0.5f);
            boolean finished = reach >= maxRadius && next >= offsets.size();
            if (finished || t > 1200) {
                supernova();
                cleanUp();
                return false;
            }
        }
        pullEntities(size);
        pullDebris(size);
        particles(size);
        if (age % 2 == 0) animateCore(size);
        return true;
    }

    private void startFeast() {
        feastStart = age;
        anchor = BlockPos.containing(center);
        offsets = new ArrayList<>();
        int r = maxRadius;
        for (int x = -r; x <= r; x++)
            for (int y = -r; y <= r; y++)
                for (int z = -r; z <= r; z++) {
                    int d = x * x + y * y + z * z;
                    if (d <= r * r) offsets.add(new int[] {x, y, z, d});
                }
        offsets.sort(Comparator.comparingInt(o -> o[3]));
        sound(SoundEvents.WARDEN_SONIC_BOOM, 8f, 0.5f);
        burst(ParticleTypes.SONIC_BOOM, center, 3, 1);
    }

    // ---- eating, spread over many ticks to limit lag ----

    private void feast(double reach) {
        int checked = 0;
        int eaten = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (next < offsets.size() && checked < 15000 && eaten < 2500) {
            int[] o = offsets.get(next);
            if (o[3] > reach * reach) break;
            next++;
            checked++;
            pos.set(anchor.getX() + o[0], anchor.getY() + o[1], anchor.getZ() + o[2]);
            if (eat(pos)) eaten++;
        }
    }

    private void eatSphere(double r) {
        BlockPos c = BlockPos.containing(center);
        int n = (int) Math.ceil(r);
        for (BlockPos pos : BlockPos.betweenClosed(c.offset(-n, -n, -n), c.offset(n, n, n))) {
            if (pos.distSqr(c) <= r * r) eat(pos);
        }
    }

    private boolean eat(BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(level, pos) < 0) return false; // bedrock survives
        if (debris.size() < 80 && level.getRandom().nextInt(60) == 0
                && state.getFluidState().isEmpty() && !state.hasBlockEntity()) {
            FallingBlockEntity flying = FallingBlockEntity.fall(level, pos.immutable(), state);
            flying.setNoGravity(true);
            flying.disableDrop();
            debris.add(flying);
        }
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        return true;
    }

    private Vec3 swirl(Vec3 from, double pull, double spin) {
        Vec3 in = center.subtract(from).normalize();
        Vec3 side = in.cross(new Vec3(0, 1, 0)).scale(spin);
        return in.scale(pull).add(side);
    }

    private void pullDebris(double size) {
        debris.removeIf(block -> {
            if (block.isRemoved()) return true;
            if (block.position().distanceTo(center) < size + 1 || block.tickCount > 100) {
                block.discard();
                return true;
            }
            block.setDeltaMovement(swirl(block.position(), 0.7, 0.5));
            block.hurtMarked = true;
            return false;
        });
    }

    private void pullEntities(double size) {
        double range = feastStart < 0 ? 14 : maxRadius + 8;
        AABB box = new AABB(center, center).inflate(range);
        for (Entity e : level.getEntities((Entity) null, box, e -> !(e instanceof Display)
                && !(e instanceof FallingBlockEntity) && !e.getUUID().equals(caster))) {
            if (e instanceof ServerPlayer p && (p.isCreative() || p.isSpectator())) continue;
            double distance = e.position().distanceTo(center);
            if (distance > range) continue;
            if (distance < size + 1.5) {
                if (e instanceof LivingEntity) e.hurtServer(level, level.damageSources().fellOutOfWorld(), 12f);
                else e.discard();
                continue;
            }
            double strength = 0.08 + 0.6 * (1 - distance / range);
            e.setDeltaMovement(e.getDeltaMovement().scale(0.85).add(swirl(e.position(), strength, strength * 0.5)));
            e.hurtMarked = true;
        }
    }

    // ---- visuals ----

    private void dot(ParticleOptions particle, Vec3 p) {
        level.sendParticles(particle, true, true, p.x, p.y, p.z, 1, 0, 0, 0, 0);
    }

    private void burst(ParticleOptions particle, Vec3 p, int count, double spread) {
        level.sendParticles(particle, true, true, p.x, p.y, p.z, count, spread, spread, spread, 0.1);
    }

    /** A particle that flies with the given velocity (count 0). */
    private void shoot(ParticleOptions particle, Vec3 p, Vec3 v, double speed) {
        level.sendParticles(particle, true, true, p.x, p.y, p.z, 0, v.x, v.y, v.z, speed);
    }

    private Vec3 ring(double angle, double r, double tilt) {
        double z = Math.sin(angle) * r;
        return center.add(Math.cos(angle) * r, z * Math.sin(tilt), z * Math.cos(tilt));
    }

    private Vec3 random() {
        var r = level.getRandom();
        return new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize();
    }

    private void particles(double size) {
        double spin = age * 0.25;
        // accretion disk: four spiral arms from gold (inner) to purple (outer)
        for (int arm = 0; arm < 4; arm++) {
            for (int i = 0; i < 30; i++) {
                double r = size * (1.4 + i * 0.09);
                double a = spin + arm * Math.PI / 2 - i * 0.18;
                dot(i < 8 ? GOLD : i < 19 ? ORANGE : PURPLE, ring(a, r, 0.3));
            }
        }
        // bright photon ring and a second, lensed ring standing upright
        for (int i = 0; i < 48; i++) {
            double a = spin * 1.5 + i * Math.PI / 24;
            dot(GOLD, ring(a, size * 1.25, 0.3));
            if (i % 2 == 0) dot(CYAN, ring(-a, size * 1.45, 1.45));
        }
        for (int i = 0; i < 50; i++) {
            dot(BLACK, center.add(random().scale(size * 0.95)));
        }
        // matter falling in
        for (int i = 0; i < 40; i++) {
            Vec3 p = center.add(random().scale(size * (2.5 + level.getRandom().nextDouble() * 3)));
            shoot(i % 2 == 0 ? ParticleTypes.END_ROD : ParticleTypes.ELECTRIC_SPARK, p, swirl(p, 1, 0.8), size * 0.12);
        }
        burst(ParticleTypes.REVERSE_PORTAL, center, 60, size);
        burst(ParticleTypes.SQUID_INK, center, 20, size * 0.3);
        // polar jets
        for (int i = 1; i <= 14; i++) {
            double h = size + i * size * 0.35 + (age % 5) * 0.3;
            Vec3 wobble = new Vec3(Math.cos(spin * 2 + i) * 0.6, 0, Math.sin(spin * 2 + i) * 0.6);
            dot(CYAN, center.add(wobble).add(0, h, 0));
            dot(PURPLE, center.subtract(wobble).add(0, -h, 0));
        }
        if (age % 15 == 0) burst(ParticleTypes.SONIC_BOOM, center, 1, 0);
    }

    private void supernova() {
        sound(SoundEvents.WARDEN_SONIC_BOOM, 10f, 0.6f);
        sound(SoundEvents.END_PORTAL_SPAWN, 8f, 1.4f);
        burst(ParticleTypes.EXPLOSION_EMITTER, center, 12, 6);
        for (int i = 0; i < 900; i++) {
            Vec3 v = random();
            shoot(i % 3 == 0 ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.END_ROD, center, v, 2.0);
        }
        for (int r = 4; r <= 32; r += 4) {
            for (int i = 0; i < 90; i++) {
                dot(r % 8 == 0 ? PURPLE : ORANGE, ring(i * Math.PI / 45, r, 0.15));
            }
        }
    }

    private void sound(SoundEvent event, float volume, float pitch) {
        level.playSound(null, center.x, center.y, center.z, event, SoundSource.PLAYERS, volume, pitch);
    }

    // ---- solid black core: spinning black_concrete block displays ----

    private void command(String format, Object... args) {
        level.getServer().getCommands().performPrefixedCommand(
                level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput(),
                String.format(Locale.ROOT, format, args));
    }

    private void spawnCore() {
        for (int i = 0; i < CUBES; i++) {
            command("summon minecraft:block_display %.2f %.2f %.2f {Tags:[\"%s\",\"%s_%d\"],"
                    + "block_state:{Name:\"minecraft:black_concrete\"},view_range:8f,teleport_duration:3,"
                    + "brightness:{sky:0,block:0},transformation:{translation:[0f,0f,0f],scale:[0f,0f,0f],"
                    + "left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f]}}",
                    center.x, center.y, center.z, id, id, i);
        }
    }

    private void animateCore(double size) {
        float side = (float) (size * 1.25);
        for (int i = 0; i < CUBES; i++) {
            Quaternionf q = new Quaternionf().rotateXYZ(i * 0.52f + age * 0.02f, i * 0.79f + age * 0.05f, i * 0.31f);
            Vector3f t = q.transform(new Vector3f(-side / 2, -side / 2, -side / 2));
            command("tp @e[tag=%s_%d,limit=1] %.2f %.2f %.2f", id, i, center.x, center.y, center.z);
            command("data merge entity @e[tag=%s_%d,limit=1] {start_interpolation:0,interpolation_duration:3,"
                    + "transformation:{translation:[%.3ff,%.3ff,%.3ff],scale:[%.3ff,%.3ff,%.3ff],"
                    + "left_rotation:[%.4ff,%.4ff,%.4ff,%.4ff],right_rotation:[0f,0f,0f,1f]}}",
                    id, i, t.x, t.y, t.z, side, side, side, q.x, q.y, q.z, q.w);
        }
    }

    private void cleanUp() {
        command("kill @e[tag=%s]", id);
        debris.forEach(Entity::discard);
        debris.clear();
    }
}
