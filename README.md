# Create: Sable Horizon 1.0.0beta

Minecraft Java 1.21.1 · NeoForge 21.1.248 · Java 21 · MIT

游戏只使用 `sablehorizon-1.21.1-1.0.0beta.jar`。必装 Create 6.0.10、Sable 2.0.6 和 Create Aeronautics Bundled 1.3.3。这里列的是推荐版本。航空学整合包已经包含 Simulated 1.3.3。飞控学和模拟铁道按需安装，玩家不需要源码附件。

## 构建这个工程

准备 JDK 21 和 Python 3，设置 `JAVA_HOME`。将工程解压到无半角冒号的路径（Windows 盘符除外）。随附的 Gradle 9.2.1 Wrapper 和 NeoForge ModDev 2.0.148 会在首次运行时下载构建工具和游戏依赖。

从上游取得下列五个 NeoForge 原包，放在项目根目录的 `input/`。Simurail 和 Flight Control 仅在编译或测试相应功能时会被引用，玩家无需为启动游戏单独安装这两项。请勿另放入 Simulated 1.3.1。

| 顺序 | 文件 | 用途 |
| --- | --- | --- |
| 1 | `sable-neoforge-1.21.1-2.0.6.jar` | 基础 API |
| 2 | `create-1.21.1-6.0.10.jar` | 基础 API |
| 3 | `simurail-0.1.4+mc1.21.1.jar` | 编译铁路接口和测试铁路 |
| 4 | `create_flight_control-neoforge-0.6.2.jar` | 编译飞控接口和测试飞控 |
| 5 | `create-aeronautics-bundled-1.21.1-1.3.3.jar` | 必装航空学与内置的 Simulated |

在项目根目录执行以下命令。准备脚本先通过 `dependencies/` 下的 JSON 文件校验 SHA-256，再把原包复制到 `dependencies/mods/`，提取 Create 和 Sable 自带的库到 `dependencies/compile/`。不要把开发用依赖目录整体放进游戏。

```bash
python3 -B tools/prepare_dependencies.py \
  input/sable-neoforge-1.21.1-2.0.6.jar \
  input/create-1.21.1-6.0.10.jar \
  input/simurail-0.1.4+mc1.21.1.jar \
  input/create_flight_control-neoforge-0.6.2.jar \
  input/create-aeronautics-bundled-1.21.1-1.3.3.jar
chmod +x source/gradlew
mkdir -p runtime
python3 -B tools/dev.py build dist
```

上面使用 macOS 或 Linux 的隔离构建脚本。若缓存齐全，在 `tools/dev.py` 后加 `--offline` 即可离线重建。Windows 可用 `py -3` 执行合为一行且去掉续行反斜杠的准备命令，再从项目根目录运行 `.\source\gradlew.bat -p source build dist`。

## 代码和产物

- `source/src/main/java/` 和 `source/src/main/resources/` 分别是模组代码和资源。加载器声明在 `source/src/main/resources/META-INF/neoforge.mods.toml`。
- `source/gradle.properties` 指定版本，`source/settings.gradle` 与 `source/build.gradle` 定义工程、构建和测试。
- `artifacts/dist/sablehorizon-1.21.1-1.0.0beta.jar` 是唯一游戏安装包。无飞控学时使用原生驾驶室，有兼容的飞控学时自动接入。
- `artifacts/dist/sablehorizon-1.21.1-1.0.0beta-sources.jar` 是供 IDE 浏览的源码附件。完整测试与构建文件在工程 ZIP 内。

已准备依赖后可顺序执行两组 GameTest。以下命令在临时目录新建测试世界。参数 `-PwithFlightControl` 只控制测试环境加载的模组与测试用例，产物相同。测试默认加载 Simurail，加 `-PwithoutRails` 可验证没有铁路模组的环境。

```bash
python3 -B tools/dev.py runGameTestServer -PfreshGameTests -PtestNamespaces=sablehorizon_rail,sablehorizon_native
python3 -B tools/dev.py runGameTestServer -PfreshGameTests -PwithFlightControl -PtestNamespaces=sablehorizon_v060,sablehorizon_v061,sablehorizon_v070,sablehorizon_v080
```

## English build notes

Install JDK 21 and Python 3. Place the five upstream NeoForge JARs listed above in `input/` and run the first command block from the project root. The script checks the pinned hashes before extracting compile libraries. Gradle downloads build dependencies on first use.

Install only the game JAR in `artifacts/dist/`. Create, Sable and Create Aeronautics are required. Use Aeronautics Bundled 1.3.3, which already includes Simulated. Flight Control and Simurail are optional in game. The second command block tests the same mod with and without Flight Control. Sable Horizon is provided under the MIT license. Third-party projects retain their respective licenses.
