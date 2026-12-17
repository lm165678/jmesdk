# SDFGI 项目配置和预览

在桌面端使用配套的引擎和 `jme3-plugins`。设备需要支持计算着色器、
SSBO、RGBA16F 颜色附件和至少 16 个片元纹理单元。内置 Lighting 和
PBRLighting 在 Forward 和延迟视口共用同一组探针。延迟路径中 Lighting
需要逐像素光照。设备能力或材质采样器预算不足时沿用原有光照。

## 推荐配置

在 **项目属性 → Render → SDFGI** 设置并应用。以下是已烘焙场景的起点。
新项目默认关闭 SDFGI，**Restore defaults** 会恢复引擎默认值。

| SDK 选项 | 建议值 | Render/project.properties |
|---|---|---|
| 启用 SDFGI / Enable SDFGI | 开 | `sdfgi.enabled=true` |
| 近景 GPU 距离场 / GPU near field | 开 | `sdfgi.gpuDistanceField=true` |
| 近景表面卡片 / Near surface cards | 有烘焙数据时开 | `sdfgi.surfaceCards=true` |
| CPU 远景和卡片 / CPU far field + cards | 开 | `sdfgi.farField=true` |
| 远景异步更新 / Async far updates | 开 | `sdfgi.asyncFarField=true` |
| 体素可见性 / Voxel visibility | 开 | `sdfgi.voxelOcclusion=true` |
| 共享体素化 / Shared voxelization | 关 | `sdfgi.sharedVoxelization=false` |
| 探针间距 / Probe spacing | 1.0 世界单位 | `sdfgi.baseProbeSpacing=1.0` |
| 最小体素边长 / Min cell size | 0，自动计算 | `sdfgi.minCellSize=0` |
| GPU 网格分辨率 / GPU grid size | 每轴 64 格 | `sdfgi.gpuGridSize=64` |
| 每探针射线数 / Rays per probe | 64 | `sdfgi.raysPerProbe=64` |
| 每帧探针数 / Probes per frame | 256 | `sdfgi.maxProbesPerFrame=256` |

同时开启近景 GPU 距离场和体素可见性后，才能勾选共享体素化。此时近景可以
复用精细的体素朝向数据，表面卡片仍可独立切换。共享约多用 4 MiB 显存。
在 TestSDFGI2 的单轴八格滚动测试中，两种表面来源都以独立生成为快。
自动计算时，独立 GPU 近景每个探针间距对应 4 至 8 格。建议固定相机路线，等探针收敛后再比较。关闭前置选项会保留共享选择。

配套引擎使用 [dev_feature_opt_sdfgi 分支](https://github.com/lm165678/jmonkeyengine/tree/dev_feature_opt_sdfgi)。
本地开发时用 `build-local-engine-sdk.bat` 更新引擎导出和 SDK，避免沿用缺少共享开关的旧插件。
详细测试见 [引擎 SDFGI 文档](https://github.com/lm165678/jmonkeyengine/blob/dev_feature_opt_sdfgi/docs/SDFGI.md)。

## 开启

1. 转换刚性模型时同时勾选 **Bake SDF** 和 **Bake surface attributes**，
   将转换后的 J3O 放入场景。变换既有实例可以复用这些数据。修改网格或
   材质后应更新相应烘焙数据。没有烘焙数据时，开启近景 GPU 距离场，
   关闭近景表面卡片、CPU 远景和卡片、远景异步更新。此时常驻的不透明刚性网格
   可提供几何、材质常量色与自发光。CPU 远景仍需要烘焙数据。
2. 打开 Java SE 项目属性，进入 **Render → SDFGI**，勾选 **Enable SDFGI**。
   选 **Apply** 刷新当前项目的 3DViewer，或选 **OK** 保存设置。
   资产目录中的 `Render/project.properties` 同时供编辑器和游戏读取。
3. 3DViewer 选择 **View → Lit**，使用 Forward 或延迟渲染。在
   **Visualize → SDFGI** 查看状态。已绑定的烘焙探针和静态光照贴图可优先
   接管接收面。要单独检查 SDFGI，可暂时取消 **Apply baked GI**，对照后
   恢复原选择。
4. 游戏在下次启动时读取项目参数。使用 SimpleApplication 时，保留
   jme3-plugins 自带的 `META-INF/services/com.jme3.app.state.ProjectAppStateProvider`
   注册信息。打包成单个 JAR 时要合并同名服务文件，保留 SDFGI 和 VT
   等模块的所有注册行。导入 `com.jme3.scene.plugins.sdf.SDFGIAppState`，
   把下列示例放在 `simpleInitApp()`。

```java
// 第一步：在项目中开启 SDFGI，选择延迟渲染并载入已烘焙场景。
viewPort.setRenderPath(com.jme3.renderer.RenderPath.Deferred);
rootNode.attachChild(assetManager.loadModel("Scenes/Baked.j3o"));
// 第二步：取得自动挂载的状态，临时启用共享体素化做对照。
SDFGIAppState gi = stateManager.getState(SDFGIAppState.class);
if (gi != null) {
    gi.setMaxProbesPerFrame(256);
    gi.setRaysPerProbe(64);
    gi.setSharedVoxelization(true);
    // 第三步：后续帧调用 gi.setSharedVoxelization(false) 恢复独立生成。
}
```

将示例路径换成项目内的 J3O。应用线程可以在帧间修改配置，其他线程通过
`Application.enqueue` 提交。切换生效的体素布局会重建网格。运行时修改不写入项目文件。
`gi.clearOverrides()` 恢复当前场景与项目合并后的配置。手动创建的状态恢复创建时的配置。运行时调用 `gi.setEnabled(false)` 会撤下资源，
再次开启需要重建历史。取消项目里的 **Enable SDFGI** 并应用可关闭项目默认值。

## 按场景调整探针间距和其他参数

1. 在 SceneComposer 打开场景 J3O，在 **Scene Detail** 面板展开 **WorldSetting → SDFGI**。默认所有项都继承项目设置。
2. 左列勾选 **Probe spacing**，右列输入本场景的世界单位间距，例如室内填 `0.5`，室外填 `2`。
   开关也能单独覆盖。例如项目关、场景开时，勾选 **Enable SDFGI** 所在行的左列和右列。
3. 点击 **Apply**，在 Lit 视图查看变化。探针间距和级联数变化会重建探针，等待 Coverage 稳定。
   用 **Ctrl+S** 保存场景。覆盖值随场景根节点的 WorldSettings 保存，项目文件保持原值。
4. 取消左列单项勾选并 Apply 可恢复该项继承。**Inherit all** 立即恢复全部继承。两种操作均可撤销。
   项目属性再次 Apply 时只更新继承项。临时调试模式可强制启用或停用预览，退出后恢复场景选择。

## 房间里的薄墙和门洞

在 **项目属性 → Render → SDFGI** 设置通用值。只调一个房间时，打开对应 J3O，
在 **SceneComposer → Scene Detail → WorldSetting → SDFGI** 勾选要覆盖的行。
开启 **GPU near field**，关闭 **Shared voxelization**，可从下列设置开始对照。

| 选项 | 房间示例 | 作用 |
|---|---:|---|
| Probe spacing | 1 | 相邻探针相距 1 个世界单位。Normal bias 仍按探针间距计算 |
| Min cell size | 0.125 | 最近一级每格的世界边长，每个探针间距有 8 格 |
| GPU grid size | 128 | 独立 GPU 近、中两级每轴各 128 格，覆盖边长分别约 16 和 32 个世界单位 |

点击 **Apply** 后等待网格重建，按 **Ctrl+S** 保存场景。用 **Visualize → SDFGI →
GPU near field distance cells** 检查门洞，再看 **Coverage** 和 **Indirect light**。
**Visibility cells** 显示独立的遮挡网格，调节距离场分辨率不会改变该图的格数。
要恢复项目设置，取消相应行的左侧勾选并应用。

保持间距 1 时，默认自动格长为 0.25，64 格覆盖约 16 个世界单位。改用上表的
128 格和 0.125 格长能在相同覆盖范围内细分几何。仅把 64 改为 128 会扩大范围，
格长保持原值。仅缩小格长会缩短覆盖距离，部分探针可能失去有效追踪数据。
从 64³ 到 128³，每级体素数增至 8 倍，距离纹理和生成用的缓冲区需要更多显存。
重点比较首次生成、跨格移动和快速转向时的 GPU 耗时，帧率变化需在目标设备上实测。

共享体素化生效时，近景距离场固定每轴 64 格，格长为探针间距的一半。面板停用
上述两项距离场设置并保留原值，取消共享后恢复。纯 CPU 模式可调格长，每轴固定
64 格。GPU 模式下的 CPU 远景和回退网格也固定每轴 64 格，按覆盖范围调整格长。

## 调试

| Visualize → SDFGI | 行为 |
|---|---|
| Use scene / project settings | 使用场景覆盖和继承的项目参数，退出调试并解除冻结 |
| Disabled in viewer | 暂停当前场景的 SDFGI 并释放资源，便于对照 |
| Preview lighting | 临时开启当前场景的正常间接光 |
| Indirect light | 只看接收面的间接光 |
| Probe cascades | 用颜色检查级联范围和过渡 |
| Visibility | 检查三线性混合的方向可见度。最终间接光还取决于探针朝向、受光和材质 |
| Coverage | 检查有效探针覆盖程度 |
| Probe positions and offsets | 正常探针按级联着色，橙色表示重定位，白色标记初始位置，红色表示无效 |
| Irradiance spheres | 检查各方向存储的辐照度除以 π 的结果 |
| Distance moment spheres | 红、绿、蓝依次表示平均距离、标准差、二阶矩，按六格追踪范围归一化 |
| Visibility cells | 查看遮挡格子的占用情况。青、黄、紫从近到远。关闭 Voxel visibility 时也能单独查看 |
| GPU near field distance cells | 开启 GPU near field 后查看两级距离纹理。青、黄代表近、中两级。显示距离不超过半个体对角线的格子，距离越大颜色越浅 |
| GPU mesh albedo | 开启 GPU near field 并关闭 Near surface cards 后查看网格提供的反射颜色。洋红色表示没有匹配到有效三角形 |
| GPU mesh world normals | 同上，显示三角形世界法线。RGB 对应 XYZ，分量从 -1 至 1 映射到 0 至 1 |
| GPU mesh emission | 同上，显示自发光。每个通道按 `L / (1 + L)` 压缩，黑色表示没有自发光 |
| Freeze probe updates | 固定探针位置与历史，相机仍可移动 |
| Reset history | 下一次未冻结的更新重新积累历史 |

鼠标悬停在工具栏状态或 SDFGI 菜单上可查看探针进度、实例数、缺页、
候选溢出及上传量。探针球会被场景深度遮挡，细网格范围内的粗层探针
自动隐藏。Forward 和延迟视口都能显示三种探针球。体素可见性模式平时跳过距离矩
计算，切到 **Distance moment spheres** 后按预算分批补齐。即使冻结，仍可补齐
缺失的距离矩，保留已有的辐照度。测量常规帧率前应退出所有调试图。
**View → SDF Global** 是独立的距离场检查工具，
会切换至 Forward。要返回光照预览，请选择 Lit。调试开关随场景关闭清除，
不会写入 J3O 或项目配置。隐藏标签页会保留已有探针网格。

## 探针更新完成却看不到效果

1. 选择 **Lit → Visualize → SDFGI → Coverage**，暂时解除冻结。
   `scheduled` 统计已调度的探针，无法保证当前物体在网格内。每级有 16 个格点，
   默认三级间距为 1、2、4，最外层每轴跨度 60，中心向外约 30 个世界单位，
   边缘一格淡出。镜头离房间很远时，可走近或增大间距再看 Coverage。
   约 56 单位宽的测试房间在室外机位可先试间距 4，小尺度室内继续优先使用细网格。
2. 选 **Indirect light** 查看实际反弹光。Coverage 亮而间接光暗时，
   再分别检查灯光、表面卡片、距离场精度和辐照度球。Visibility 与最终亮度含义不同。
   一整栋复杂建筑只使用一份低分辨率无符号 SDF 时，薄墙和门洞可能难以区分。
3. 选 **Preview lighting** 恢复正常预览，用 **Disabled in viewer** 对照。
   选 **Use scene / project settings** 恢复场景与项目合并后的配置及更新。修改过的项目间距需在属性页还原并应用。

透明队列始终使用 Forward，按本层表面位置全分辨率采样，保留材质透明度。
半透明接收间接漫反射不会自动产生透射、折射或透明阴影。无光照材质及未接入
的自定义着色器不会自动采样。引擎示例 `jme3test.sdf.TestSdfGi` 中按 P 切换
渲染路径，按 T 显示或隐藏两块 50% 透明面板。

## 大世界代理

使用模型内嵌烘焙数据时，**World index** 留空即可。若已用引擎
`SdfGiWorld` 的 `add` 和 `save` 离线生成代理索引，填写从资产目录
开始的相对路径，例如 `GI/City-v1.j3o`，并随项目分发索引及全部代理 J3O。
索引引用各实例的世界变换和边界。移动建筑或修改模型后应重新生成相应数据。
一个烘焙根是一个读取单元，建议先按空间拆分过大的建筑。引擎同时接收场景
和代理索引的数据。为避免重复，已登记到索引的建筑应另存为不含内嵌烘焙
数组的可见模型，保留源资产。工具栏状态会提示活跃、等待、失败和超预算的数量。
清空索引路径并应用可恢复使用场景内嵌数据。

## 旋转方向光时加快间接光刷新

在 **Lit** 视图解除 **Freeze probe updates**，固定相机，选择 **Indirect light**。
转动方向光时，当前帧会读取新方向。每级有 16³ 个探针，受 **Probes per frame**
限制，未轮到的探针仍显示上次的结果。引擎会在预算内优先更新可能影响视野的探针，
连续旋转时保留遍历进度。停转后继续分批更新，补齐交错射线的两组样本。

先将 **GPU target (ms)** 设为 0，避免自动缩减探针预算。可将 **Probes per frame**
从 256 提到 512，同时将 **Rays per probe** 从 64 降至 32。两组每帧最多均为
16,384 条主射线。第二组每帧覆盖更多探针，单个探针可能更嘈杂，更新和写回的
开销也可能增加。**Hysteresis** 只控制可复用历史的权重，调低它不会增加每帧
刷新的探针数。设为 0 会关闭历史融合与交错采样。对照后恢复原参数并应用。

## 预算

| 项目选项 | 默认值 | 调整方法 |
|---|---:|---|
| Enable SDFGI | 关 | 缺少项目文件时也保持关闭 |
| Half resolution | 关 | 仅减半延迟接收的采样宽高。Forward、调试图或缺少两个额外纹理单元时使用全分辨率 |
| Probe spacing | 1 | 最近一级的探针间距，世界单位。室内优先保持细网格，室外可按资产尺寸放大 |
| Min cell size | 0 | 0 自动计算，手动范围 0.015625 至 64 个世界单位。自动时独立 GPU 格长取 0.25 并限制在探针间距的 1/8 至 1/4 之间，CPU 取间距的一半 |
| GPU grid size | 64 | 独立 GPU 近景每轴可选 64 或 128 格。共享体素化和 CPU 固定 64 格 |
| Cascades | 3 | 每级间距翻倍，增加覆盖距离 |
| Probes per frame | 256 | 每帧探针更新预算，减小会延长收敛时间 |
| GPU target (ms) | 0 | `sdfgi.gpuTargetMs` 为 0 时关闭自动调整。大于 0 时以距离场和追踪更新的 GPU 耗时为目标调节探针更新数，每帧探针数仍为上限。最大可填 16 毫秒，不含屏幕采样或整帧开销 |
| Rays per probe | 64 | 减小可降低追踪开销，也会增加噪声 |
| Max trace steps | 32 | 步数上限过低可能错过表面 |
| Intensity | 1 | 间接光增益，0 暂停效果 |
| Hysteresis | 0.9 | 历史权重越大，连续采样结果越平滑。光源版本变化时，轮到更新的探针会丢弃失效的旧历史 |
| Normal bias | 0.2 | 按探针间距计的法线偏移，过大可能漏光 |
| World index | 空 | 可选的 `sdfgi.worldIndex` 代理索引键 |
| Proxy budget (MiB) | 128 | `sdfgi.streamMiB` 控制代理的 CPU 预留预算，范围 8 至 4096 MiB，另计 GPU 和可见模型 |

可将鼠标悬停在输入框查看范围。**Restore defaults** 只重置 SDFGI 组，
需应用后才会保存。先固定视角和实际内部分辨率，分别比较关闭、
冻结更新和正常更新。半分辨率减轻接收端工作，探针追踪、冷启动和
移动时的流送成本仍需分别测量。编辑器帧率包含 AWT 和工具开销。
