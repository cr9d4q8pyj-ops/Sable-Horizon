# 开发依赖

`mods/` 中放原始 Sable NeoForge 2.0.6、Create 1.21.1 6.0.10、Simurail 0.1.4+mc1.21.1 和 Create Simulated 1.3.1 JAR。前两项校验见 `lock.json`，后两项见 `rail-lock.json`。不要改名或把其他版本直接替换进去。

`compile/` 中放原始 JAR 的 `META-INF/jarjar/` 嵌入依赖，用于编译 API。运行时由 NeoForge 从上游原始包解析嵌入依赖，不能把这些副本再放进玩家实例的 mods 目录。

在项目根目录运行：

```sh
python3 tools/prepare_dependencies.py /path/to/sable.jar /path/to/create.jar /path/to/simurail.jar /path/to/simulated.jar
```

工具先校验全部输入，再复制和解出编译依赖；也保留仅传 Sable、Create 两项的准备方式。当前源码还需要下面的飞控编译依赖；`-PwithoutRails` 仅移除测试运行时的列车模组，用于可选依赖检查。源码包不重新发布第三方文件。

上游下载入口：[Sable 2.0.6](https://www.curseforge.com/minecraft/mc-mods/sable/files/9043865)、[Create](https://www.curseforge.com/minecraft/mc-mods/create)。Simurail、Simulated 的原始包来自工作区已有文件。

## 0.4 导航开发依赖

`mods/create_flight_control-neoforge-0.6.2.jar` 是驾驶室适配的编译依赖，校验信息见 `flight-lock.json`。[飞控学项目入口](https://modrinth.com/project/IGVrnkhH)。不安装时控制功能降级，不能执行自动飞行。

`mods/create-aeronautics-bundled-1.21.1-1.3.3.jar` 为本轮原生飞行测试的运行环境，校验见 `aeronautics-lock.json`。[Aeronautics 项目入口](https://modrinth.com/project/oWaK0Q19)。两份锁定记录中的 URL 指向本次固定版本，不表示支持任意新版本。按锁定文件准备 JAR，并校验 SHA-256；现有基础 `prepare_dependencies.py` 不会自动下载这两项。

开发运行通过 `-PwithFlightControl` 同时添加飞控学与 Aeronautics bundled。该组合使用 Aeronautics 内含的 Simulated 1.3.3，不再添加旧版独立 Simulated 1.3.1，避免重复模组 ID。`compile/` 的嵌入依赖仅供编译，不能复制到玩家 mods。导航配方中的物理组装器需要 Simulated；玩家不使用模拟铁道时无需 Simurail。

0.4.0-prototype.3 已在 NeoForge 21.1.248 实际构建，16 项专服 GameTest 通过，客户端与全部组合仍未验收。完整依赖表与使用步骤见 [导航说明](../docs/导航系统使用说明.md)。
