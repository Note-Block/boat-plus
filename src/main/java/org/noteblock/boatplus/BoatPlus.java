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
 * BoatPlus（仅拴绳交互，完全不改船的移动/速度）
 * - shift + 空手右键任意绳结持有者（船/生物，不含玩家）：把它的下游绳转给玩家
 * - 船被破坏：上下游每根绳各掉 1 个拴绳
 * 船的驾驶、拉回、断绳全部交给原版。
 */
public final class BoatPlus extends JavaPlugin implements Listener {

    private boolean debug;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        debug = getConfig().getBoolean("debug", false);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("BoatPlus 已启用(仅拴绳交互, 船驾驶完全原版) - BoatPlus enabled (leash interaction only, vanilla boat driving)");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (!(event.getRightClicked() instanceof Entity holder) || holder instanceof Player) {
            return;
        }
        Player player = event.getPlayer();
        debugLog("交互实体: " + holder.getType() + " sneaking=" + player.isSneaking()
                + " vehicle=" + (player.getVehicle() == null ? "无" : player.getVehicle().getType()));
        if (!player.isSneaking()) {
            return;
        }
        if (player.getVehicle() != null && player.getVehicle() != holder) {
            return;
        }
        if (!player.getInventory().getItemInMainHand().getType().isAir()
                || !player.getInventory().getItemInOffHand().getType().isAir()) {
            return;
        }
        List<Leashable> downstream = findLeashedTo(holder);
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
        if (!(event.getVehicle() instanceof Boat boat)) {
            return;
        }
        Location loc = boat.getLocation();
        for (Leashable leashed : findLeashedTo(boat)) {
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

    private List<Leashable> findLeashedTo(Entity holder) {
        List<Leashable> result = new ArrayList<>();
        for (Entity nearby : holder.getNearbyEntities(16.0, 16.0, 16.0)) {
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
        loc.getWorld().dropItemNaturally(loc, new ItemStack(Material.LEAD));
    }

    private void debugLog(String text) {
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
            reloadConfig();
            debug = getConfig().getBoolean("debug", false);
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
                sender.sendMessage("§eBoatPlus(仅拴绳交互) debug=" + debug);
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
