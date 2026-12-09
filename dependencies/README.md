# 开发依赖

本项目不重新发布第三方模组。运行环境：Minecraft 1.21.1、Java 21、NeoForge 21.1.248。

| 依赖 | 已验证版本 | 锁定信息 |
| --- | --- | --- |
| Create | 6.0.10 | `lock.json` |
| Sable | 2.0.6 | `lock.json` |
| Flight Control | 0.6.2 | `flight-lock.json` |
| Aeronautics bundled | 1.3.3，含 Simulated 1.3.3 | `aeronautics-lock.json` |
| Simurail（可选） | 0.1.4+mc1.21.1 | `rail-lock.json` |
| Xaero World Map（可选，仅客户端） | NeoForge 1.21.1 / 1.47.0 | `optional/xaero-lock.json` |

按锁定记录的版本、下载地址和校验信息准备原始 JAR，放入 `dependencies/mods/`。地图 JAR 放入 `dependencies/optional/`。锁定文件表示本版测试环境，不代表任意新版本的兼容保证。

[Create](https://www.curseforge.com/minecraft/mc-mods/create)、[Sable](https://www.curseforge.com/minecraft/mc-mods/sable)、[Flight Control](https://modrinth.com/project/IGVrnkhH)、[Aeronautics](https://modrinth.com/project/oWaK0Q19)。其余传递依赖按上游声明安装。

基础准备工具会校验并提取 Sable/Create 内嵌编译依赖：

```sh
python3 tools/prepare_dependencies.py /path/to/sable.jar /path/to/create.jar
```

可追加 Simurail 和旧独立 Simulated 两个参数，供历史轨道测试环境使用，校验见 `rail-lock.json`。Flight Control 与 Aeronautics 按各自锁定表另行准备。

`compile/` 仅存放从原始 JAR 提取的编译依赖，运行时由 NeoForge 从上游原包解析，不能再复制到玩家 `mods`。

开发运行 `-PwithFlightControl` 使用 Flight Control 与 Aeronautics bundled，使用其内含 Simulated 1.3.3，不加入旧独立 Simulated 1.3.1。`-PwithoutRails` 移除测试运行时的 Simurail；`-PwithXaero` 加入可选地图测试依赖。
