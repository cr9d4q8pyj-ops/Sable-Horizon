package com.vicoleagues.sablehorizon.navigation;

import com.vicoleagues.sablehorizon.airport.AirlineFlight;
import com.vicoleagues.sablehorizon.cockpit.CockpitControl;
import java.util.ArrayList;
import net.minecraft.nbt.ListTag;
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
        control.tuning().mode().save(out);
        out.putBoolean("RailAvailable",com.vicoleagues.sablehorizon.compat.CompatibilityGate.simurailAvailable);
        if(control.tuning().airplane())control.airplane().dynamics().describe(out);
        var telemetry = control.telemetry();
        out.putBoolean("Assembled", sub != null);
        out.putBoolean("Editable", player.getAbilities().mayBuild
                && (binding == null || binding.owner.equals(player.getUUID()) || player.hasPermissions(2)));
        var tuning=control.tuning();
        var settings=binding==null?tuning.settings():binding.route;
        out.putInt("CruiseY",settings.cruiseHeight());
        out.putDouble("MaxSpeed",settings.maxSpeed());
        out.putDouble("MaxAcceleration",settings.maxAcceleration());
        out.putBoolean("AutoCruiseY",tuning.automaticHeight() && (binding==null || tuning.configured()));
        boolean recovering=binding!=null&&binding.recovery.active();
        out.put("Pid", (recovering?NavigationPidSettings.DEFAULT:tuning.effective(settings.pid())).save());
        out.putString("PidSource",recovering?"recovery":settings.pid().equals(NavigationPidSettings.DEFAULT)
                ? tuning.source(false) : "cockpit");
        var rows=new ListTag();
        if (binding!=null) {
            out.putInt("RouteRevision",binding.routeRevision);
            for (var stop:binding.route.stops()) {
                var row=stop.save();
                row.putString("Station",stop.station().toString());
                var station=data.stations.get(stop.station());
                row.putString("Name",station==null?"<站点已删除>":station.name());
                if(station!=null)station.settings().mode().save(row);
                row.putInt("Wait",stop.waitTicks()/20);
                rows.add(row);
            }
        }
        out.put("Route",rows);
        out.putBoolean("Available", control.supportsNavigation());
        out.putInt("Detected", telemetry.detected());
        out.putInt("Controlled", telemetry.controlled());
        out.putInt("Busy", telemetry.busy());
        out.putString("State", binding == null ? "UNBOUND" : binding.status);
        out.putString("Fault", binding == null ? "" : binding.fault);
        out.putString("Next", "");
        if (tuning.railway()) tuning.rail().describe(player,entity,out);
        if (sub == null) return out;
        var point = NavigationService.cockpitPosition(sub, entity);
        String name=NavigationService.vehicleName(sub);
        out.putString("Name",tuning.railway()?tuning.rail().serviceName(name):name);
        out.putString("Vehicle", sub.getUniqueId().toString());
        out.putDouble("X", point.x); out.putDouble("Y", point.y); out.putDouble("Z", point.z);
        if (binding != null) {
            if(binding.airline!=null)binding.airline.describe(out,data,binding);
            out.putDouble("Speed", binding.speed);
            out.putDouble("ErrorDistance", binding.error);
            out.putInt("NextCruiseY", binding.route.cruiseHeight(binding.next));
            out.putDouble("NextMaxSpeed", binding.route.maxSpeed(binding.next));
            var station = data.stations.get(binding.route.stops().get(binding.next).station());
            if (station != null) out.putString("Next", station.name());
        }
        return out;
    }

    static String edit(ServerPlayer player, BlockPos pos, int action, String text) {
        return edit(player,pos,action,text,0,-1);
    }

    static String edit(ServerPlayer player, BlockPos pos, int action, String text, int value, int row) {
        var entity = NavigationAccess.entity(player.serverLevel(), pos);
        if (!(entity instanceof CockpitControl control)) throw new IllegalStateException("驾驶室已移除");
        var sub = NavigationAccess.subAt(player.serverLevel(), pos);
        var data = NavigationData.get(player.serverLevel());
        var binding = sub == null ? null : data.bindings.get(sub.getUniqueId());
        if (!player.getAbilities().mayBuild
                || binding != null && !binding.owner.equals(player.getUUID()) && !player.hasPermissions(2))
            throw new IllegalStateException("只有航班绑定者或管理员可修改该载具");
        if (control.tuning().railway() && !control.tuning().rail().editable(player))
            throw new IllegalStateException("sablehorizon.rail.owner");
        if(action==NavigationMenu.RAIL_CONFIG) {
            if(!control.tuning().railway() || binding!=null || player.isSpectator()
                    || !(player.containerMenu instanceof NavigationMenu menu) || menu.kind!=NavigationMenu.COCKPIT
                    || !menu.pos.equals(pos) || !menu.stillValid(player) || !menu.display.getString("LayoutId").equals(text)
                    || text.isEmpty() || !player.serverLevel().mayInteract(player,pos))
                throw new IllegalStateException("sablehorizon.rail.stale");
            control.tuning().rail().configure(player,entity,text,value,row);
            return value==1 || value==4?"sablehorizon.rail.cab_saved":"sablehorizon.rail.profile_saved";
        }
        if (action == NavigationMenu.RAIL_SERVICE) {
            if (!control.tuning().railway() || binding!=null || player.isSpectator()
                    || !(player.containerMenu instanceof NavigationMenu menu) || menu.kind != NavigationMenu.COCKPIT
                    || !menu.pos.equals(pos) || !menu.stillValid(player))
                throw new IllegalArgumentException("sablehorizon.rail.input");
            var state=new CompoundTag();
            control.tuning().rail().describe(player,entity,state);
            if (value!=RailSchedule.PAUSE && (!text.equals(state.getString("RailRevision")) || text.isEmpty()))
                throw new IllegalStateException("sablehorizon.rail.stale");
            control.tuning().rail().command(player,entity,value,row);
            return "";
        }
        if (action == NavigationMenu.RAIL_DRIVE) {
            if (!control.tuning().railway() || !text.isEmpty() || row != 0 || player.isSpectator()
                    || !(player.containerMenu instanceof NavigationMenu menu) || menu.kind != NavigationMenu.COCKPIT
                    || !menu.pos.equals(pos) || !menu.stillValid(player))
                throw new IllegalArgumentException("sablehorizon.rail.input");
            control.tuning().rail().drive(player, entity, value);
            return "";
        }
        if (action == NavigationMenu.MODE) {
            var mode=TransportMode.selection(text);
            if (mode==control.tuning().mode()) return "";
            if (control.tuning().railway() && control.tuning().rail().bound()
                    && com.vicoleagues.sablehorizon.compat.CompatibilityGate.simurailAvailable)
                throw new IllegalStateException("sablehorizon.rail.unlink");
            if (binding!=null) throw new IllegalStateException("请先解除导航绑定");
            if (control.piloted()) throw new IllegalStateException("请先退出手动驾驶");
            ModeRules.checkParked(sub);
            control.stopCockpit();
            control.tuning().mode(mode);
            entity.setChanged();
            player.serverLevel().sendBlockUpdated(pos,entity.getBlockState(),entity.getBlockState(),2);
            return "sablehorizon.ui.mode_saved";
        }
        if (action == NavigationMenu.RENAME) {
            String name = text.trim();
            if (name.isEmpty() || name.length() > 48 || name.chars().anyMatch(c -> Character.isISOControl(c) || c == '§'))
                throw new IllegalArgumentException("载具名称需为 1–48 字，不能含控制字符");
            if (sub == null) throw new IllegalStateException("请先装配载具再命名");
            sub.setName(name);
            if(control.tuning().railway()){control.tuning().rail().renamed();entity.setChanged();}
            if (binding != null) {
                binding.vehicleName = name;
                data.setDirty();
            }
            return "sablehorizon.ui.vehicle_named";
        }
        if (binding!=null && (NavigationService.cockpit(sub)!=entity
                || (binding.airline!=null)!=control.tuning().airplane()))
            throw new IllegalStateException("驾驶室与航线不匹配");
        if (action == NavigationMenu.FLIGHT_SETTINGS || action == NavigationMenu.STOP_SETTINGS) {
            var tuning=control.tuning();
            if (!tuning.airplane()) tuning.mode().requireAirship();
            var current=binding==null?tuning.settings():binding.route;
            boolean automatic=tuning.automaticHeight() && (binding==null || tuning.configured());
            var fields=text.split(",",-1);
            NavigationRoute candidate;
            if (action==NavigationMenu.FLIGHT_SETTINGS) {
                if(fields.length!=2 || tuning.airplane() && !fields[1].isBlank())
                    throw new IllegalArgumentException("无效航行设置");
                double speed=FlightLimits.parse(fields[0]);
                double acceleration=tuning.airplane()?current.maxAcceleration():Double.parseDouble(fields[1]);
                automatic=tuning.airplane() && value==Integer.MIN_VALUE;
                int height=automatic ? (binding==null ? NavigationRoute.DEFAULT_CRUISE_HEIGHT
                        : ModeRules.editedRoute(data,NavigationRoute.EMPTY,current.stops()).cruiseHeight()) : value;
                candidate=current.withFlightSettings(height,speed,acceleration);
            } else {
                if (binding==null || binding.routeRevision!=value || fields.length!=3 || row<0 || row>=current.stops().size()
                        || !current.stops().get(row).station().toString().equals(fields[2]))
                    throw new IllegalStateException("航段已变化，请重新选择");
                Integer height=fields[0].isBlank()?null:Integer.valueOf(fields[0]);
                Double speed=fields[1].isBlank()?null:FlightLimits.parse(fields[1]);
                var stops=new ArrayList<>(current.stops());
                var stop=stops.get(row);
                stops.set(row,new NavigationRoute.Stop(stop.station(),stop.waitTicks(),stop.waypoint(),
                        stop.waitForSignal(),height,speed));
                candidate=current.withStops(stops);
            }
            if(tuning.airship())candidate=candidate.withPid(tuning.effective(candidate.pid()));
            if (binding!=null) {
                if(tuning.airplane())AirlineFlight.check(data,binding.dimension,candidate);
                else if(!data.validAirship(binding.dimension,candidate))
                    throw new IllegalStateException("请检查航线与站点，巡航 Y 不得低于各站停靠高度");
                if(current.cruiseHeight(binding.next)!=candidate.cruiseHeight(binding.next))binding.terrain.reset();
                binding.replaceSettings(candidate);
                data.setDirty();
            }
            tuning.remember(candidate,automatic);
            entity.setChanged();
            return action==NavigationMenu.FLIGHT_SETTINGS ? "sablehorizon.ui.cockpit_flight_saved" : "sablehorizon.ui.cockpit_leg_saved";
        }
        if (action == NavigationMenu.PID_SETTINGS) {
            control.tuning().mode().requireAirship();
            var settings = NavigationPidSettings.parse(text);
            boolean recovering=binding!=null&&binding.recovery.active();
            if(!recovering)control.configureNavigationPid(settings);
            control.tuning().set(settings);
            if(binding!=null) {
                binding.replaceSettings(binding.route.withPid(settings));
                data.setDirty();
            }
            entity.setChanged();
            return recovering?"sablehorizon.ui.cockpit_pd_saved_recovery":"sablehorizon.ui.cockpit_pd_saved";
        }
        throw new IllegalArgumentException("未知驾驶室操作");
    }

}
