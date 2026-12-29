# SDK Radiosity Lightmaps

## 使用步骤

1. 在可编辑的 SceneComposer 场景中，将参与者设为 Static，确保模型有法线。打开左侧 Baked Lightmaps。Baker 默认仍为 Probe GI，选择 Radiosity 进入离线烘焙。原有 Probe GI 的 Apply / Regen 继续使用原流程。
2. 初次验证可用 Preview。默认 High 用每个接收网格 512 的最小边长、64 半球、3 次漫反射反弹、2 级插值、0.01 阈值和 64 条 BVH 射线。普通网格默认复用 UV2，缺失时在副本上展开，Regenerate UV2 可强制重排。TerrainPatch 固定按完整高度网格建立 UV2，不拆顶点。
   - 如果网格有材质贴图但缺少主 UV（TexCoord），烘焙会保留几何、遮挡和反弹，使用材质常量与网格法线。完成提示显示数量，日志按烘焙顺序列出前 10 个网格。其他共用材质的网格仍按各自的 UV 采样。运行时材质和原始 UV 不变。
   - UV2 只用于定位 Lightmap。若要让缺少主 UV 的网格准确反映颜色贴图、镂空遮罩、法线或自发光贴图，请补全原模型的主 UV 后再烘焙。仅勾选 Regenerate UV2 无法恢复这些信息。
3. 在下表中选择光照来源。Integrator 默认仍为 OpenGL hemicube，勾选 Two OpenGL contexts 可对不同网格并发，默认关闭。CPU BVH 不创建原生 GL 上下文。分层地形采集和可选直接光深度捕获仍需编辑器的渲染上下文。
   - 大型植被场景可先选 Preview，再将 Integrator 改为 **OpenGL BVH**，保留 BVH rays / texel = 16、Diffuse bounces = 1，点击 Bake Lightmaps。这个选项使用独立进程中的一个桌面 GL 3.2 上下文，每次把一批有效纹素交给片元着色器遍历场景 BVH，同时累积能量和方向矩。半球尺寸、插值、双上下文在此模式下不生效。采样噪声明显时可提高 BVH rays / texel。它和原来的半立方体积分使用不同的采样方法，结果有差异。
   - GPU BVH 需要足够大的纹理缓冲和两个浮点颜色输出。显存、纹理缓冲或索引超限时，请改选 CPU BVH。改回 OpenGL hemicube 可恢复半立方体算法。切换积分器后重新点击 Bake Lightmaps，无须重排 UV2 或清空场景。三种算法的缓存相互隔离，取消期间不会发布未完成结果。
   - 同一张树叶贴图在 OpenGL hemicube 每个上下文中按贴图编号、材质透明度及裁切阈值共用 R8 遮罩。OpenGL BVH 按贴图编号只上传一份原始 Alpha，命中时按材质独立判断。每个网格自己的辐射度、UV2 和 Lightmap 保持独立。
   - 两种 OpenGL 模式都自动修复封闭物体接触处的背面漏光，适用于间接光和 AO。第一次使用新版时直接点 Bake Lightmaps，不必重排已有 UV2，也不用先清空旧结果。原生包版本变化会让旧传输缓存失效。该修复不依赖柔化、接缝平滑或 UV 岛外侧的 Dilation 开关。CPU BVH 保持现有算法。
   - 仅对单个网格内按相同位置连接、绕序向外且每条边有两个反向面的封闭部分生效。对其背面保留深度，写零颜色和零有效性。半球有效权重或 BVH 有效射线比例不超过 90% 的纹素跳过 CPU 补算，最终在原始 UV 拓扑上逐圈从有效邻居填入辐照度与方向信息。没有有效邻居的孤立区域保持空白。开放面、内向房间、分散在多个网格中的壳体和带镂空贴图的材质仍按双面处理。实际几何缝隙需要检查模型。
   - 使用两种 OpenGL 积分器时，按需勾选 `Soften indirect (OpenGL)`。默认关闭。勾选后，所有反弹结束再对最终间接光 RGB 做两遍平滑，限定在有覆盖且拓扑相连的区域，根据法线和亮度降低跨边权重。接触面的小细节也可能柔化。覆盖率、方向数据、直接光层和实时阴影不受该开关影响。
   - 切换后点击 Bake Lightmaps，不用重新生成 UV2。开关状态参与缓存键，不能直接使用另一档的结果。取消勾选再烘焙恢复清晰版本。CPU BVH、AO only 和仅直接光时开关置灰。OpenGL BVH 关闭柔化时仍保留低射线数降噪，勾选后使用两遍表面柔化处理间接光。切回 OpenGL 时保留本次面板的勾选状态。
4. 点击 Bake Lightmaps。面板和 NetBeans 任务进度显示阶段、反弹次数、Geometry 编号和百分比。每个接收网格等权。半立方体进度由三角形和插值轮次估计，GPU BVH 进度按已处理批次的纹素范围估计，不能据此精确估算剩余时间。Cancel 在发布之前可用，停止私有进程并等待所有线程退出。Java 预处理和后处理在检查点结束，已提交的结果用 Ctrl+Z 撤销。
5. 用 Ctrl+S 保存带绑定的场景。贴图存放在项目的 `GI/Lightmaps/Radiosity/<revision>/`。Directional indirect Lightmaps 和 Use Lightmap mipmaps 控制已有数据的回放，重新生成方向或 mip 数据需要烘焙。修改地形高度、材质、光源或静态几何后重烘焙。
6. Clear Scene Lightmaps... 同时移除两种来源的场景绑定和 Radiosity 的独立阴影快照节点，保留普通 Probe Volume、UV2、源材质和磁盘资产。Ctrl+Z 恢复。为避免损坏其他引用和撤销历史，旧资产文件不会自动删除。

| 目的 | 设置 | 回放 |
| --- | --- | --- |
| 间接光，默认 | Indirect lighting 开，Bake direct 关 | 烘焙漫反射间接辐照度，直接光、高光、阴影实时 |
| 间接光和静态平行光直射阴影 | 同时开 Directional lights、Indirect lighting 和 Bake direct (directional)，关闭 AO only | 支持 GiBakedDirect 的接收物使用静态直射层，仍保留动态遮挡和实时材质响应 |
| AO | AO only | 白色天空余弦加权可见性，以辐照度写入间接光层，替换这次的正常传输 |

只要平行光直射和静态阴影时，勾选 Directional lights 和 Bake direct (directional)，同时关闭 Indirect lighting、Sky lighting 和 AO only。没有独立阴影遮罩输出，也不把 AO 单独作为 GI 的附加通道。天空和间接光可单独设置。静态 EnvironmentLight 使用已捕获 SH，AmbientLight 按常量天空处理，缺少两者时使用 Fallback sky 的线性灰度，默认 0。任意天空盒着色器不自动转为 SH。没有光源或发光面的封闭场景可能全黑。

## 与引擎的接口

- 静态常规三角网格支持 PBRLighting 和 Lighting 的漫反射、贴图与法线。PBR 读取金属度、粗糙度、发光和 AlphaDiscardThreshold。漫反射传输不做镜面反弹。排除骨骼、Morph、已识别的风动、透明混合、天空和动态物体。自定义材质的任意 GLSL、单独遮罩、顶点位移或所有纹理组合不保证能还原。
- 分层地形限定 Terrain、HeightBasedTerrain、TerrainLighting、PBRTerrain、AdvancedPBRTerrain 五个内置材质。为每块 TerrainPatch 建完整 LOD0 代理，使用已有 GBuffer 技术正交采集线性漫反射和有贴图时的法线，再在离线线程做方向变换。发布时在最新条带副本上添加 UV2。相机切换 LOD 不会使正在进行的作业失效。不同 LOD 的真实表面可能有高度误差，尤其是陡坡和跨块边界。此步骤要求可读取浮点 MRT 的渲染器。
- 原生计算直接用接收点的线性辐照度。发射端漫反射乘反照率并除以 π。相邻反弹使用整场景的两套结果缓冲。OpenGL hemicube 在首轮用半球视图直接积分方向性天空光和可见网格，均匀天空仍用清屏色，后续反弹不再额外注入天空光。CPU BVH 用于直接可见性、半立方体的方向梯度和缺失样本，以及独立 CPU 积分。OpenGL BVH 将场景树上传一次，每轮只更新上一轮整场的出射辐亮度，未命中射线只在首轮采样天空。所有模式都在上一轮结束后才发布下轮输入。CPU 射线按纹素和反弹轮次确定性旋转。低于 1024 条射线时 CPU 能量和方向矩会自动降噪，256 条及以上减少一遍。OpenGL hemicube 使用独立 worker 的 OpenGL 3.2，上下文之间不共享 GPU 对象。双上下文仅当至少两个网格时生效，有额外显存和调度成本。每轮结束后所有工作线程同步才发布下一轮输入。
- SDK 私有副本 ProbeLightmapChartOwnership、ProbeLightmapSeamBlend 和 ProbeLightmapMipChain 分别标记 UV 岛、缝合连续边和生成防串色层级。空区扩张受岛归属限制，不能安全缩小时停止生成 mip。输出单层线性 RGBA16F 的 ProbeLightmapAsset，RGB 为辐照度，A 为覆盖率。天空能量已计入，hasSkyBand 为 false。没有独立的弯曲天空方向和天空可见性层。可选方向图保存有符号梯度与烘焙法线响应。Lighting 不声明方向和直接层，跳过附加绑定。运行时仍使用 ProbeLightmapControl。
- 直接层调用现有 BakedDirectionalShadow.capture、ProbeLightmapBaker.bakeDirect 和 ProbeLightmapAsset.withDirect。平行光和几何设为 Static，灯开启 Cast Shadow，固定投影物用 Cast 或 CastAndReceive，接收物用 Receive 或 CastAndReceive。最多四盏，深度图每盏 1024。只有直接阴影引用需要额外的 GiProbeVolume 元数据，不生成探针网格。静态深度按世界坐标供动态角色接收，角色等快照外投影物仍实时投影。普通条带地形、镂空材质、蒙皮和不合格投影物不会进入引擎静态深度快照。只有这类物体时，不能选择直接阴影烘焙。
- 烘焙后保留固定投影物的 Cast 或 CastAndReceive、原平行光的 Enabled 和 Cast Shadow，以及角色的 Receive 或 CastAndReceive。快照有效时引擎会自动剔除快照已包含的静态投影物。把其中一件改为 Off 或 Receive 会让包含它的整张静态快照失效。角色通过世界坐标查静态深度，不读取地面 UV2。
- 支持直接层的 PBR 材质保留运行时法线、高光、动态阴影等。点光和聚光参与间接传输，其直接光和阴影保持实时。没有新增纯 Lightmap Only 渲染路径。现有快照对投影物和灯的变动有有效性检查，修改后需重烘焙。避免同时使用旧的直接光快照和新的一套重叠配置。
- 增量缓存按场景快照、传输参数和原生包指纹复用上次完整传输。只修改接缝和 mip 等后处理时可命中。几何、光照或材质变化可能通过多轮反弹影响全场，当前全部重算，没有跨局部编辑的逐块增量缓存。每个参与者在传输过程中需要驻留，先在小场景确认显存和内存预算。

## Native artifacts and diagnostics

The SDK stages six pinned native JARs into the cluster's lib/lightmapper directory. Neither the game classpath nor the SDK JVM loads these libraries. A private launcher selects the colocated DLL, SO or dylib and invokes jme_lightmapper_run. The worker directory must allow execution. Windows uses WGL, Linux uses EGL desktop OpenGL, and macOS uses CGL. If context creation fails, select CPU BVH. Only Windows x86_64 was run on hardware here.

From the SDK root on Windows x64 with an existing development cluster, JDK 25 and matching game libraries, run these isolated checks.

```powershell
./tools/verify-radiosity.ps1 -Jdk $env:JAVA_HOME -GameAssets D:/MyWorks/Jme3/Projects/TestGame/assets -Playback
```

Omit -GameAssets to skip the optional Sponza sample. The Sponza subset covers single and dual hemicube contexts and the single-context OpenGL BVH path. Add -FullSponza for the slower 103-mesh CPU case. Outputs and stdout go to a unique build/radiosity-check-* directory. The existing SDK is never launched.

For a native release only, use CMake with MSVC x64, Python 3 and Zig 0.14.1 on Windows. Run from this directory.

```powershell
./build-release.ps1 -ZigRoot '<directory containing zig.exe>'
```

This builds and runs the Windows numerical diagnostics, cross-compiles the other five targets and regenerates the six private native JARs, licenses and sha256.properties. Check the sources and bundles together. Validate each OS and CPU on actual hardware before release. The vendored ands/lightmapper header retains its original license and adds the SDK material-normal and rejected-hemisphere hooks, boundary handling and per-context jitter.

## 天空遮挡与实时反射

1. 在 Baked Lightmaps 选择 Radiosity，开启 Sky lighting。第一轮用静态直接光和已启用的自发光计算表面出射光。只有未命中有效表面的半球样本才读取天空。后续轮次接收上一轮反射光，未命中返回黑色。不会读取编辑器已经着色的画面。
2. Far plane 仍约束反弹、平行光阴影射线和 AO。第一轮天空可见性检测会覆盖导出的静态场景，超出 Far 的不透明物体只遮挡天空。透明裁剪开口仍能透光。改用新烘焙器后重新烘焙才能更新旧贴图。旧版生成的合并格式可继续读，未新增天空通道。
3. 若室内金属或粗糙表面仍反射天空，在 WorldSetting → GI streaming 勾选 GI specular occlusion，点 Apply 对比，取消勾选再次 Apply 可恢复。此设置按 GI 亮度和粗糙度估算镜面遮挡，无需重新烘焙，也不代表逐方向天空可见度。

OpenGL BVH 将上一轮整场辐亮度分成最多 11 页，每页上限为设备纹理缓冲区限制与 67,108,864 纹素中的较小值。只改变传输布局，保留分辨率和精度。其他几何及遮罩缓冲区仍有各自的设备限制。
