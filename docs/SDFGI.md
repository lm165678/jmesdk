# SDFGI 项目配置和预览

在桌面端使用配套的引擎和 `jme3-plugins`。设备需要支持计算着色器、
SSBO、RGBA16F 颜色附件和至少 16 个片元纹理单元。内置 Lighting 和
PBRLighting 在 Forward 和延迟视口共用同一组探针。延迟路径中 Lighting
需要逐像素光照。设备能力或材质采样器预算不足时沿用原有光照。

## 开启

1. 转换刚性模型时同时勾选 **Bake SDF** 和 **Bake surface attributes**，
   将转换后的 J3O 放入场景。变换既有实例可以复用这些数据。修改网格或
   材质后应更新相应烘焙数据。没有数据的模型仍可接收间接光，但不会为
   SDFGI 追踪提供几何和表面信息。
2. 打开 Java SE 项目属性，进入 **Build → Render**，勾选 **Enable SDFGI**。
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
// 第二步：取得启动时自动挂载的状态，按需临时改变更新预算。
SDFGIAppState gi = stateManager.getState(SDFGIAppState.class);
if (gi != null) {
    gi.setMaxProbesPerFrame(128);
    gi.setRaysPerProbe(32);
    // 第三步：需要恢复时调用 gi.clearOverrides()。
}
```

将示例路径换成项目内的 J3O。应用线程可以在帧间修改配置，其他线程通过
`Application.enqueue` 提交。运行时调用 `gi.setEnabled(false)` 会撤下资源，
再次开启需要重建历史。取消项目里的 **Enable SDFGI** 并应用可关闭项目默认值。

## 调试

| Visualize → SDFGI | 行为 |
|---|---|
| Use project settings | 使用项目开关和参数，退出调试并解除冻结 |
| Disabled in viewer | 暂停当前场景的 SDFGI 并释放资源，便于对照 |
| Preview lighting | 临时开启当前场景的正常间接光 |
| Indirect light | 只看接收面的间接光 |
| Probe cascades | 用颜色检查级联范围和过渡 |
| Visibility | 检查三线性混合的方向可见度。最终间接光还取决于探针朝向、受光和材质 |
| Coverage | 检查有效探针覆盖程度 |
| Probe positions and offsets | 正常探针按级联着色，橙色表示重定位，白色标记初始位置，红色表示无效 |
| Irradiance spheres | 检查各方向存储的辐照度除以 π 的结果 |
| Distance moment spheres | 红、绿、蓝依次表示平均距离、标准差、二阶矩，按六格追踪范围归一化 |
| Freeze probe updates | 固定探针位置与历史，相机仍可移动 |
| Reset history | 下一次未冻结的更新重新积累历史 |

鼠标悬停在工具栏状态或 SDFGI 菜单上可查看探针进度、实例数、缺页、
候选溢出及上传量。探针球会被场景深度遮挡，细网格范围内的粗层探针
自动隐藏。球体叠加仅在延迟视口显示，Forward 下显示正常光照并给出提示。
切回延迟渲染可以继续看球体。测量常规帧率前应退出所有调试图。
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
   选 **Use project settings** 恢复项目配置及更新。修改过的项目间距需在属性页还原并应用。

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

## 预算

| 项目选项 | 默认值 | 调整方法 |
|---|---:|---|
| Enable SDFGI | 关 | 缺少项目文件时也保持关闭 |
| Half resolution | 关 | 仅减半延迟接收的采样宽高。Forward、调试图或缺少两个额外纹理单元时使用全分辨率 |
| Probe spacing | 1 | 最近一级的探针间距，世界单位。室内优先保持细网格，室外可按资产尺寸放大 |
| Cascades | 3 | 每级间距翻倍，增加覆盖距离 |
| Probes per frame | 256 | 每帧探针更新预算，减小会延长收敛时间 |
| GPU target (ms) | 0 | `sdfgi.gpuTargetMs` 为 0 时关闭自动调整。大于 0 时以距离场和追踪更新的 GPU 耗时为目标调节探针更新数，每帧探针数仍为上限。最大可填 16 毫秒，不含屏幕采样或整帧开销 |
| Rays per probe | 64 | 减小可降低追踪开销，也会增加噪声 |
| Max trace steps | 32 | 步数上限过低可能错过表面 |
| Intensity | 1 | 间接光增益，0 暂停效果 |
| Hysteresis | 0.9 | 历史权重越大，光照变化后的残留时间越长 |
| Normal bias | 0.2 | 按探针间距计的法线偏移，过大可能漏光 |
| World index | 空 | 可选的 `sdfgi.worldIndex` 代理索引键 |
| Proxy budget (MiB) | 128 | `sdfgi.streamMiB` 控制代理的 CPU 预留预算，范围 8 至 4096 MiB，另计 GPU 和可见模型 |

可将鼠标悬停在输入框查看范围。**Restore defaults** 只重置 SDFGI 组，
需应用后才会保存。先固定视角和实际内部分辨率，分别比较关闭、
冻结更新和正常更新。半分辨率减轻接收端工作，探针追踪、冷启动和
移动时的流送成本仍需分别测量。编辑器帧率包含 AWT 和工具开销。
