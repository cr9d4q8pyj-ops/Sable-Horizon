package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** Reach and menu identity are checked by NavigationMenu before these server edits. */
final class CockpitManagement {
    private CockpitManagement() {}

    static CompoundTag snapshot(ServerPlayer player, BlockPos pos) {
        var out = new CompoundTag();
        var entity = NavigationAccess.entity(player.serverLevel(), pos);
        if (!(entity instanceof CockpitControl control)) return out;
        var sub = NavigationAccess.subAt(player.serverLevel(), pos);
        var data = NavigationData.get(player.serverLevel());
        var binding = sub == null ? null : data.bindings.get(sub.getUniqueId());
        var telemetry = control.telemetry();
        out.putBoolean("Assembled", sub != null);
        out.putBoolean("Editable", player.getAbilities().mayBuild
                && (binding == null || binding.owner.equals(player.getUUID()) || player.hasPermissions(2)));
        boolean recovering=binding!=null&&binding.recovery.active();
        out.put("Pid", (recovering?NavigationPidSettings.DEFAULT:
                control.tuning().effective(binding == null ? NavigationPidSettings.DEFAULT : binding.route.pid())).save());
        out.putString("PidSource",recovering?"recovery":control.tuning().source(binding!=null));
        out.putBoolean("Available", control.supportsNavigation());
        out.putInt("Detected", telemetry.detected());
        out.putInt("Controlled", telemetry.controlled());
        out.putInt("Busy", telemetry.busy());
        out.putString("State", binding == null ? "UNBOUND" : binding.status);
        out.putString("Fault", binding == null ? "" : binding.fault);
        out.putString("Next", "");
        if (sub == null) return out;
        var point = NavigationService.cockpitPosition(sub, entity);
        out.putString("Name", NavigationService.vehicleName(sub));
        out.putString("Vehicle", sub.getUniqueId().toString());
        out.putDouble("X", point.x); out.putDouble("Y", point.y); out.putDouble("Z", point.z);
        if (binding != null) {
            out.putDouble("Speed", binding.speed);
            out.putDouble("ErrorDistance", binding.error);
            out.putInt("CruiseY", binding.route.cruiseHeight(binding.next));
            var station = data.stations.get(binding.route.stops().get(binding.next).station());
            if (station != null) out.putString("Next", station.name());
        }
        return out;
    }

    static String edit(ServerPlayer player, BlockPos pos, int action, String text) {
        var entity = NavigationAccess.entity(player.serverLevel(), pos);
        if (!(entity instanceof CockpitControl control)) throw new IllegalStateException("驾驶室已移除");
        var sub = NavigationAccess.subAt(player.serverLevel(), pos);
        var data = NavigationData.get(player.serverLevel());
        var binding = sub == null ? null : data.bindings.get(sub.getUniqueId());
        if (!player.getAbilities().mayBuild
                || binding != null && !binding.owner.equals(player.getUUID()) && !player.hasPermissions(2))
            throw new IllegalStateException("只有航班绑定者或管理员可修改该载具");
        if (action == NavigationMenu.RENAME) {
            String name = text.trim();
            if (name.isEmpty() || name.length() > 48 || name.chars().anyMatch(c -> Character.isISOControl(c) || c == '§'))
                throw new IllegalArgumentException("载具名称需为 1–48 字，不能含控制字符");
            if (sub == null) throw new IllegalStateException("请先装配载具再命名");
            sub.setName(name);
            if (binding != null) {
                binding.vehicleName = name;
                data.setDirty();
            }
            return "sablehorizon.ui.vehicle_named";
        }
        if (action == NavigationMenu.PID_SETTINGS) {
            var settings = NavigationPidSettings.parse(text);
            boolean recovering=binding!=null&&binding.recovery.active();
            if(!recovering)control.configureNavigationPid(settings);
            control.tuning().set(settings);
            entity.setChanged();
            return recovering?"sablehorizon.ui.cockpit_pd_saved_recovery":"sablehorizon.ui.cockpit_pd_saved";
        }
        throw new IllegalArgumentException("未知驾驶室操作");
    }
}
