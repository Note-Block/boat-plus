package org.noteblock.boatplus;

import io.papermc.paper.entity.Leashable;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

/**
 * BoatPlus（合并原 BoatPlus 与 BoatStep）。
 *
 * 本插件提供：
 * - 拴绳交互：Shift + 空手右键转移下游拴绳；船破坏时掉落拴绳；
 * - 船只机动：冰面/水面边缘自动跨越台阶、水下防下沉。
 *
 * 所有功能开关和数值都在 config.yml 中配置；原版船驾驶、拉回和断绳逻辑保持不变。
 */
public final class BoatPlus extends JavaPlugin implements Listener {

    private boolean debug;

    private boolean leashEnabled;
    private boolean transferOnRightClick;
    private boolean dropOnBoatBreak;
    private int dropCountPerLeash;
    private double leashSearchRadius;
    private boolean requireSneaking;
    private boolean requireEmptyHand;
    private boolean onlyWhenNotRidingOtherEntity;

    private BoatStepController stepController;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        stepController = new BoatStepController(this);
        loadPluginConfig();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(stepController, this);
        stepController.start();
        getLogger().info("BoatPlus 已启用（拴绳交互 + 船只跨台阶/防下沉）- BoatPlus enabled");
    }

    @Override
    public void onDisable() {
        if (stepController != null) {
            stepController.shutdown();
        }
        getLogger().info("BoatPlus 已关闭 - BoatPlus disabled");
    }

    private void loadPluginConfig() {
        debug = getConfig().getBoolean("debug", false);

        leashEnabled = getConfig().getBoolean("leash.enabled", true);
        transferOnRightClick = getConfig().getBoolean("leash.transfer-on-right-click", true);
        dropOnBoatBreak = getConfig().getBoolean("leash.drop-on-boat-break", true);
        dropCountPerLeash = Math.max(0, getConfig().getInt("leash.drop-count-per-leash", 1));
        leashSearchRadius = Math.max(1.0, getConfig().getDouble("leash.search-radius", 16.0));
        requireSneaking = getConfig().getBoolean("leash.require-sneaking", true);
        requireEmptyHand = getConfig().getBoolean("leash.require-empty-hand", true);
        onlyWhenNotRidingOtherEntity = getConfig().getBoolean("leash.only-when-not-riding-other-entity", true);

        if (stepController != null) {
            stepController.reload(getConfig());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!leashEnabled || !transferOnRightClick) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (!(event.getRightClicked() instanceof Entity holder) || holder instanceof Player) {
            return;
        }
        Player player = event.getPlayer();
        if (requireSneaking && !player.isSneaking()) {
            return;
        }
        if (onlyWhenNotRidingOtherEntity && player.getVehicle() != null && player.getVehicle() != holder) {
            return;
        }
        if (requireEmptyHand
                && (!player.getInventory().getItemInMainHand().getType().isAir()
                || !player.getInventory().getItemInOffHand().getType().isAir())) {
            return;
        }

        debugLog("交互实体: " + holder.getType() + " sneaking=" + player.isSneaking()
                + " vehicle=" + (player.getVehicle() == null ? "无" : player.getVehicle().getType()));

        List<Leashable> downstream = findLeashedTo(holder, leashSearchRadius);
        debugLog("实体 " + holder.getUniqueId() + " 下游绳=" + downstream.size());
        if (downstream.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        int taken = 0;
        for (Leashable leashed : downstream) {
            boolean ok = leashed.setLeashHolder(player);
            if (!ok) {
                leashed.setLeashHolder(null);
                ok = leashed.setLeashHolder(player);
            }
            if (ok) {
                taken++;
            } else {
                debugLog("转移失败: " + leashed.getType());
            }
        }
        debugLog("玩家 " + player.getName() + " 接过 " + taken + " 根绳 - took over ropes");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onVehicleDestroy(VehicleDestroyEvent event) {
        if (!leashEnabled || !dropOnBoatBreak) {
            return;
        }
        if (!(event.getVehicle() instanceof Boat boat)) {
            return;
        }
        Location loc = boat.getLocation();
        for (Leashable leashed : findLeashedTo(boat, leashSearchRadius)) {
            leashed.setLeashHolder(null);
            dropLead(loc);
        }
        if (boat instanceof Leashable leashable && leashable.isLeashed()) {
            try {
                leashable.setLeashHolder(null);
            } catch (IllegalStateException ignored) {
            }
            dropLead(loc);
        }
    }

    private List<Leashable> findLeashedTo(Entity holder, double radius) {
        List<Leashable> result = new ArrayList<>();
        for (Entity nearby : holder.getNearbyEntities(radius, radius, radius)) {
            if (!(nearby instanceof Leashable leashable)) {
                continue;
            }
            try {
                if (leashable.isLeashed() && leashable.getLeashHolder() != null
                        && leashable.getLeashHolder().getUniqueId().equals(holder.getUniqueId())) {
                    result.add(leashable);
                }
            } catch (IllegalStateException ignored) {
            }
        }
        return result;
    }

    private void dropLead(Location loc) {
        for (int i = 0; i < dropCountPerLeash; i++) {
            loc.getWorld().dropItemNaturally(loc, new ItemStack(Material.LEAD));
        }
    }

    void debugLog(String text) {
        if (debug) {
            getLogger().info("[debug] " + text);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage("§c只有 OP 可以使用此命令。");
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage("§e/boatplus reload");
            sender.sendMessage("§e/boatplus debug on|off|info|test");
            return true;
        }
        String sub = args[0].toLowerCase();
        if ("reload".equals(sub)) {
            loadPluginConfig();
            getLogger().info("BoatPlus 配置已重载 - config reloaded");
            sender.sendMessage("§aBoatPlus 配置已重载。");
            return true;
        }
        if ("debug".equals(sub)) {
            String action = args.length >= 2 ? args[1].toLowerCase() : "info";
            if ("on".equals(action) || "off".equals(action)) {
                debug = "on".equals(action);
                sender.sendMessage("§aBoatPlus debug = " + debug);
                getLogger().info("BoatPlus debug = " + debug + " - debug toggled");
                return true;
            }
            if ("info".equals(action)) {
                sender.sendMessage("§eBoatPlus debug=" + debug
                        + " 拴绳=" + leashEnabled + " 跨台阶=" + getConfig().getBoolean("step.enabled", true)
                        + " 防下沉=" + getConfig().getBoolean("anti-sink.enabled", true));
                return true;
            }
            if ("test".equals(action)) {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("§c该测试只能由玩家执行。");
                    return true;
                }
                Location start = player.getLocation().add(player.getLocation().getDirection().normalize().multiply(2));
                Boat previous = null;
                Boat first = null;
                for (int i = 0; i < 3; i++) {
                    Location loc = start.clone().add(player.getLocation().getDirection().normalize().multiply(i * 2));
                    Boat boat = (Boat) player.getWorld().spawnEntity(loc, EntityType.OAK_BOAT);
                    if (previous != null) {
                        ((Leashable) boat).setLeashHolder(previous);
                    } else {
                        first = boat;
                    }
                    previous = boat;
                }
                sender.sendMessage("§a已生成 3 艘测试船。");
                if (first != null) {
                    sender.sendMessage("§7第一条: " + first.getUniqueId());
                }
                return true;
            }
            sender.sendMessage("§c未知 debug 子命令: " + action);
            return true;
        }
        sender.sendMessage("§c未知子命令: " + sub);
        return true;
    }
}
