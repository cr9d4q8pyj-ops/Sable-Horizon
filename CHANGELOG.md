## Create: Sable Horizon 0.8.0

**Flight Control is now optional.** Use a Blaze Cockpit and shaft thrusters to pilot a Sable craft or run scheduled flights with Create and Sable. Existing builds can keep using Flight Control. The same JAR supports both setups.

### What's new since 0.7.1

- The cockpit holds altitude and heading, shares thrust across supported engines, and compensates for uneven layouts and engine loss when enough control authority remains.
- Connect a shaft to the back of a Shaft Thruster. Each RPM supplies 1 N of available thrust, up to 256 N. Aim at it to check actual thrust, available thrust and RPM. The input shaft follows Create's rotation, and the faint exhaust follows output.
- Use the Orbit Linker to select individual engines or a group. Sneak and right-click opposite corners, then right-click the cockpit to apply the selection.
- Scheduled flights can climb over terrain and touch down on a flat, dry, solid pad. Radar shows queue position, and waiting craft keep their holding positions as the queue changes.
- Hold the Ponder key over a supported item for 11 lessons in English and Simplified Chinese.

### Installation and flight notes

Back up your world. Install matching versions on client and server. Requires Minecraft 1.21.1, Java 21, NeoForge 21.1.248 or later in 21.1.x, Create 6.0.10 or later in 6.0.x, and Sable 2.0.4 or later in 2.0.x. Keep any mods that supply blocks in your world. Flight Control integration was tested with 0.6.2 and Aeronautics bundled 1.3.3.

Terrain scans use heightmaps and assume open sky. They cannot detect moving craft or plan tunnel routes. Flights can wait for unknown terrain. Touchdown requires a loaded pad. When upgrading from beta.11 or earlier test builds with shaft thrusters, start directly powered thrusters at a quarter of the previous RPM.

## 中文说明

**飞控学现为可选依赖。** 使用烈焰人驾驶室和轴驱推进器即可手动驾驶或运行自动航线。保留飞控学的旧载具也可以使用同一个安装包。

### 相比 0.7.1 的主要更新

- 驾驶室支持定高、定向和混合动力分配。剩余动力和力矩充足时，可补偿不对称布局或部分引擎损坏。
- 从轴驱推进器背面接入传动杆。每 1 RPM 提供 1 N 可用推力，最高 256 N。对准方块即可查看实际推力、可用推力和转速。接头与传动杆同步旋转，淡蓝喷流随实际推力变化。
- 星轨编组枪支持单选和批量框选。潜行右键选择两个对角，松开潜行后右键驾驶室即可应用。
- 自动航线支持爬升越障和在平整、干燥、坚实的平台上接地。雷达显示泊位排队顺序，队列变化时其余载具保持各自的等待位置。
- 内置 11 幕中英文思索教程。将鼠标移到相关物品上，按住思索键即可查看。

### 安装与航行提示

升级前请备份世界，客户端和服务端安装相同版本。需要 Minecraft 1.21.1、Java 21、NeoForge 21.1.248 至 21.1.x、机械动力 6.0.10 至 6.0.x、Sable 2.0.4 至 2.0.x。请保留旧世界中提供方块的模组。飞控学兼容测试使用 0.6.2 和 Aeronautics 整合版 1.3.3。

地形扫描依赖高度图，适合开阔天空，无法识别移动载具或规划隧道路径。遇到未知地形时航班可能等待，接地平台需要保持加载。从 Beta.11 或更早的轴驱测试版升级时，无驾驶室调节的直驱推进器建议先降至原转速的四分之一。
