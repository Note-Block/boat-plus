package org.noteblock.boatplus;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * BoatPlus 中的船只机动模块（原 BoatStep）。
 *
 * 负责：
 * - 船在冰面/水面边缘提前跨越台阶；
 * - 水下船防止持续下沉。
 *
 * 所有数值和开关由 BoatPlus/config.yml 的 step、anti-sink 段控制。
 */
public final class BoatStepController implements Listener {

    private final BoatPlus plugin;

    private boolean stepEnabled = true;
    private double maxStepHeight = 1.1;
    private double minStepHeight = 0.05;
    private double extraLift = 0.1;
    private double leadMargin = 0.2;
    private double horizontalAdvance = 0.1;
    private double minSpeed = 0.03;
    private int cooldownTicks = 2;
    private boolean allowWaterToIce = true;
    private boolean allowLandToIce = true;
    private boolean allowIceToBlock = true;
    private boolean allowPlayerBoats = true;
    private boolean allowEmptyBoats = true;

    private boolean antiSinkEnabled = true;
    private double antiSinkIdleUpwardSpeed = 0.1;
    private boolean antiSinkReverseDownward = true;
    private int antiSinkCheckIntervalTicks = 1;

    private static final double EPS = 1.0E-7;

    private final Map<UUID, TimedMotion> lastMotion = new HashMap<>();
    private final Map<UUID, TeleportOffset> pendingOffsets = new HashMap<>();
    private final Map<UUID, Integer> cooldown = new HashMap<>();
    private int tick = 0;
    private BukkitTask task;

    public BoatStepController(BoatPlus plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (task == null) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        lastMotion.clear();
        pendingOffsets.clear();
        cooldown.clear();
    }

    public void reload(FileConfiguration config) {
        stepEnabled = config.getBoolean("step.enabled", true);
        maxStepHeight = Math.max(0.0, config.getDouble("step.max-step-height", 1.1));
        minStepHeight = Math.max(0.0, config.getDouble("step.min-step-height", 0.05));
        extraLift = Math.max(0.0, config.getDouble("step.extra-lift", 0.1));
        leadMargin = Math.max(0.0, config.getDouble("step.lead-margin", 0.2));
        horizontalAdvance = Math.max(0.0, config.getDouble("step.horizontal-advance", 0.1));
        minSpeed = Math.max(0.0, config.getDouble("step.min-speed", 0.03));
        cooldownTicks = Math.max(0, config.getInt("step.cooldown-ticks", 2));
        allowWaterToIce = config.getBoolean("step.allow-water-to-ice", true);
        allowLandToIce = config.getBoolean("step.allow-land-to-ice", true);
        allowIceToBlock = config.getBoolean("step.allow-ice-to-block", true);
        allowPlayerBoats = config.getBoolean("step.allow-player-boats", true);
        allowEmptyBoats = config.getBoolean("step.allow-empty-boats", true);

        antiSinkEnabled = config.getBoolean("anti-sink.enabled", true);
        antiSinkIdleUpwardSpeed = Math.max(0.0, config.getDouble("anti-sink.idle-upward-speed", 0.1));
        antiSinkReverseDownward = config.getBoolean("anti-sink.reverse-downward-speed", true);
        antiSinkCheckIntervalTicks = Math.max(1, config.getInt("anti-sink.check-interval-ticks", 1));

        if (!stepEnabled) {
            // 关闭跨台阶时丢弃旧状态，避免重新打开后使用过期偏移。
            pendingOffsets.clear();
            cooldown.clear();
            lastMotion.clear();
        }
    }

    private void tick() {
        tick++;
        cooldown.entrySet().removeIf(entry -> entry.getValue() <= tick);

        if (!antiSinkEnabled) {
            return;
        }
        if (antiSinkCheckIntervalTicks > 1 && tick % antiSinkCheckIntervalTicks != 0) {
            return;
        }

        // 禁止船在完全入水后继续下沉：向下速度按同速反向，静止时给一个向上速度。
        for (World world : Bukkit.getWorlds()) {
            for (Boat boat : world.getEntitiesByClass(Boat.class)) {
                if (!boat.isValid() || boat.isDead()) {
                    continue;
                }
                Boat.Status status = boat.getStatus();
                if (status != Boat.Status.UNDER_WATER && status != Boat.Status.UNDER_FLOWING_WATER) {
                    continue;
                }
                Vector velocity = boat.getVelocity();
                if (velocity.getY() < 0.0) {
                    if (antiSinkReverseDownward) {
                        boat.setVelocity(new Vector(velocity.getX(), -velocity.getY(), velocity.getZ()));
                    }
                } else if (velocity.getY() == 0.0 && antiSinkIdleUpwardSpeed > 0.0) {
                    boat.setVelocity(new Vector(velocity.getX(), antiSinkIdleUpwardSpeed, velocity.getZ()));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onVehicleMove(VehicleMoveEvent event) {
        if (!stepEnabled) {
            return;
        }
        if (!(event.getVehicle() instanceof Boat boat)) {
            return;
        }
        if (!boat.isValid() || boat.isDead()) {
            lastMotion.remove(boat.getUniqueId());
            return;
        }

        UUID id = boat.getUniqueId();
        long now = boat.getWorld().getFullTime();
        Vector rawMovement = new Vector(
                event.getTo().getX() - event.getFrom().getX(),
                0.0,
                event.getTo().getZ() - event.getFrom().getZ());
        Vector movement = rawMovement.clone();
        TeleportOffset pending = pendingOffsets.remove(id);
        if (pending != null) {
            // 这次移动包含刚刚的水平传送位移，扣除它，避免速度被当成翻倍。
            movement.subtract(pending.offset);
        }
        TimedMotion previous = lastMotion.get(id);
        Vector motion = movement;
        if (previous != null && now - previous.tick >= 0 && now - previous.tick <= 1) {
            motion = preferStronger(movement, previous.motion);
        }
        lastMotion.put(id, new TimedMotion(now, motion));

        tryStep(boat, motion);
    }

    private void tryStep(Boat boat, Vector recentMotion) {
        Integer until = cooldown.get(boat.getUniqueId());
        if (until != null && until > tick) {
            return;
        }
        Boat.Status status = boat.getStatus();
        if (status != Boat.Status.ON_LAND && status != Boat.Status.IN_WATER) {
            return;
        }
        if (status == Boat.Status.IN_WATER && !allowWaterToIce) {
            return;
        }

        Vector velocity = boat.getVelocity();
        Vector currentHorizontal = new Vector(velocity.getX(), 0.0, velocity.getZ());
        Vector motion = preferStronger(currentHorizontal, recentMotion);
        double speed = motion.length();
        if (speed < minSpeed) {
            return;
        }

        Player controller = findController(boat);
        if (controller != null && !allowPlayerBoats) {
            return;
        }
        if (controller == null && !allowEmptyBoats) {
            return;
        }

        Vector direction = motion.clone().multiply(1.0 / speed);
        BoundingBox box = boat.getBoundingBox();

        double leadDistance = speed + leadMargin;
        ObstacleHit hit = findObstacle(boat.getWorld(), box, direction, leadDistance);
        if (hit == null || hit.distance > leadDistance + EPS) {
            return;
        }
        double delta = hit.topY - box.getMinY();
        boolean obstacleIce = isIce(hit.block.getType());
        boolean supportIce = isOnIce(boat, box);
        if (delta <= minStepHeight || delta > maxStepHeight + 0.001) {
            return;
        }

        if (status == Boat.Status.IN_WATER) {
            if (!allowWaterToIce || !obstacleIce) {
                return;
            }
        } else {
            boolean landToIce = allowLandToIce && obstacleIce;
            boolean iceToBlock = allowIceToBlock && supportIce;
            if (!landToIce && !iceToBlock) {
                return;
            }
        }

        Location to = boat.getLocation().clone();
        to.setX(to.getX() + direction.getX() * (hit.distance + horizontalAdvance));
        to.setY(to.getY() + delta + extraLift);
        to.setZ(to.getZ() + direction.getZ() * (hit.distance + horizontalAdvance));
        Vector keep = new Vector(motion.getX(), 0.0, motion.getZ());

        if (controller != null) {
            // 玩家驾驶的船：只发 ClientboundMoveVehiclePacket（只改位置，不改速度）。
            Vector teleportOffset = new Vector(
                    to.getX() - boat.getLocation().getX(), 0.0,
                    to.getZ() - boat.getLocation().getZ());
            pendingOffsets.put(boat.getUniqueId(), new TeleportOffset(teleportOffset, tick));
            sendMoveVehicle(controller, to);
            boat.setFallDistance(0.0f);
            cooldown.put(boat.getUniqueId(), tick + cooldownTicks);
        } else if (boat.teleport(to, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN,
                io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS,
                io.papermc.paper.entity.TeleportFlag.Relative.VELOCITY_X,
                io.papermc.paper.entity.TeleportFlag.Relative.VELOCITY_Y,
                io.papermc.paper.entity.TeleportFlag.Relative.VELOCITY_Z)) {
            // 空船：服务端传送并保留水平速度。
            boat.setVelocity(keep);
            boat.setFallDistance(0.0f);
            cooldown.put(boat.getUniqueId(), tick + cooldownTicks);
        }
    }

    private static Player findController(Boat boat) {
        for (Entity passenger : boat.getPassengers()) {
            if (passenger instanceof Player player) {
                return player;
            }
        }
        return null;
    }

    private void sendMoveVehicle(Player player, Location loc) {
        try {
            Object nmsPlayer = player.getClass().getMethod("getHandle").invoke(player);
            Field connectionField = nmsPlayer.getClass().getField("connection");
            Object connection = connectionField.get(nmsPlayer);

            Class<?> vec3Class = Class.forName("net.minecraft.world.phys.Vec3");
            Constructor<?> vec3Ctor = vec3Class.getConstructor(double.class, double.class, double.class);
            Object vec3 = vec3Ctor.newInstance(loc.getX(), loc.getY(), loc.getZ());

            Class<?> packetClass = Class.forName("net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket");
            Constructor<?> packetCtor = packetClass.getConstructor(vec3Class, float.class, float.class);
            Object packet = packetCtor.newInstance(vec3, loc.getYaw(), loc.getPitch());

            Method send = null;
            for (Method method : connection.getClass().getMethods()) {
                if (method.getName().equals("send") && method.getParameterCount() == 1
                        && method.getParameterTypes()[0].isAssignableFrom(packetClass)) {
                    send = method;
                    break;
                }
            }
            if (send == null) {
                send = connection.getClass().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
            }
            send.invoke(connection, packet);
        } catch (Exception ignored) {
        }
    }

    private static Vector preferStronger(Vector first, Vector second) {
        if (second.lengthSquared() <= first.lengthSquared()) {
            return first;
        }
        if (first.lengthSquared() <= 1.0E-12 || first.dot(second) > 0.0) {
            return second;
        }
        return first;
    }

    private static boolean isOnIce(Boat boat, BoundingBox box) {
        Location location = boat.getLocation();
        int x = (int) Math.floor(location.getX());
        int z = (int) Math.floor(location.getZ());
        int y = (int) Math.floor(box.getMinY() - 0.05);
        Block block = boat.getWorld().getBlockAt(x, y, z);
        return isIce(block.getType());
    }

    private static boolean isIce(Material type) {
        return type == Material.ICE || type == Material.PACKED_ICE
                || type == Material.BLUE_ICE || type == Material.FROSTED_ICE;
    }

    // ------------------------------------------------------------------
    // 前向扫掠（船体完整碰撞箱，角落也能检测到）
    // ------------------------------------------------------------------
    private ObstacleHit findObstacle(World world, BoundingBox origin, Vector direction, double range) {
        double dx = direction.getX() * range;
        double dz = direction.getZ() * range;
        double distance = Math.hypot(dx, dz);
        if (distance < EPS) {
            return null;
        }
        BoundingBox broadphase = new BoundingBox(
                Math.min(origin.getMinX(), origin.getMinX() + dx),
                origin.getMinY(),
                Math.min(origin.getMinZ(), origin.getMinZ() + dz),
                Math.max(origin.getMaxX(), origin.getMaxX() + dx),
                origin.getMaxY(),
                Math.max(origin.getMaxZ(), origin.getMaxZ() + dz));

        int minX = (int) Math.floor(broadphase.getMinX());
        int maxX = (int) Math.floor(broadphase.getMaxX());
        int minY = (int) Math.floor(broadphase.getMinY());
        int maxY = (int) Math.floor(broadphase.getMaxY());
        int minZ = (int) Math.floor(broadphase.getMinZ());
        int maxZ = (int) Math.floor(broadphase.getMaxZ());

        ObstacleHit nearest = null;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (block.getType().isAir()) {
                        continue;
                    }
                    for (BoundingBox raw : block.getCollisionShape().getBoundingBoxes()) {
                        BoundingBox candidate = raw.clone().shift(x, y, z);
                        double hitDistance = sweepHitDistance(origin, dx, dz, distance, candidate);
                        if (hitDistance < 0.0) {
                            continue;
                        }
                        double topY = findObstacleTop(block, candidate);
                        if (nearest == null || hitDistance < nearest.distance
                                || (hitDistance == nearest.distance && topY > nearest.topY)) {
                            nearest = new ObstacleHit(block, hitDistance, topY);
                        }
                    }
                }
            }
        }
        return nearest;
    }

    private static double sweepHitDistance(BoundingBox origin, double dx, double dz,
                                           double distance, BoundingBox candidate) {
        if (origin.getMaxY() <= candidate.getMinY() || origin.getMinY() >= candidate.getMaxY()) {
            return -1.0;
        }
        if (origin.overlaps(candidate)) {
            return -1.0;
        }
        double[] x = axisTimes(origin.getMinX(), origin.getMaxX(),
                candidate.getMinX(), candidate.getMaxX(), dx);
        double[] z = axisTimes(origin.getMinZ(), origin.getMaxZ(),
                candidate.getMinZ(), candidate.getMaxZ(), dz);
        if (x == null || z == null) {
            return -1.0;
        }
        double rawEntry = Math.max(x[0], z[0]);
        if (rawEntry < 0.0) {
            return -1.0;
        }
        double entry = Math.max(0.0, rawEntry);
        double exit = Math.min(1.0, Math.min(x[1], z[1]));
        return entry <= exit ? entry * distance : -1.0;
    }

    private static double[] axisTimes(double originMin, double originMax,
                                      double candidateMin, double candidateMax, double delta) {
        if (Math.abs(delta) < 1.0E-12) {
            if (originMax > candidateMin && originMin < candidateMax) {
                return new double[]{Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};
            }
            return null;
        }
        double first = (candidateMin - originMax) / delta;
        double second = (candidateMax - originMin) / delta;
        return new double[]{Math.min(first, second), Math.max(first, second)};
    }

    private double findObstacleTop(Block hitBlock, BoundingBox contact) {
        double top = contact.getMaxY();
        int x = hitBlock.getX();
        int z = hitBlock.getZ();
        int y = hitBlock.getY();
        World world = hitBlock.getWorld();
        while (true) {
            Block current = world.getBlockAt(x, y, z);
            boolean changed;
            do {
                changed = false;
                for (BoundingBox raw : current.getCollisionShape().getBoundingBoxes()) {
                    BoundingBox box = raw.clone().shift(x, y, z);
                    if (overlapsHorizontally(box, contact)
                            && box.getMinY() <= top + EPS
                            && box.getMaxY() > top + EPS) {
                        top = box.getMaxY();
                        changed = true;
                    }
                }
            } while (changed);
            y++;
            Block next = world.getBlockAt(x, y, z);
            boolean continues = false;
            for (BoundingBox raw : next.getCollisionShape().getBoundingBoxes()) {
                BoundingBox box = raw.clone().shift(x, y, z);
                if (overlapsHorizontally(box, contact)
                        && box.getMinY() <= top + EPS
                        && box.getMaxY() > top + EPS) {
                    continues = true;
                    break;
                }
            }
            if (!continues) {
                break;
            }
        }
        return top;
    }

    private static boolean overlapsHorizontally(BoundingBox a, BoundingBox b) {
        return a.getMaxX() > b.getMinX() && a.getMinX() < b.getMaxX()
                && a.getMaxZ() > b.getMinZ() && a.getMinZ() < b.getMaxZ();
    }

    private record TeleportOffset(Vector offset, int tick) {
    }

    private record TimedMotion(long tick, Vector motion) {
    }

    private record ObstacleHit(Block block, double distance, double topY) {
    }
}
