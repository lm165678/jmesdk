# 电影编辑器 / Cinematics editor

## Jungle 启动巡游与黑场转场

在 TestForest 中右击 `assets/Movies/JungleTour/JungleTour.j3o`，选择 **Open in Cinematics**。
第 0 帧开始播放，八段镜头共 150 秒。场景直接引用 `Scenes/JungleFoliage.j3o`。
相机轨道同时记录位置、朝向和垂直视野角。原始贝塞尔曲线已采样为 CAMERA 关键帧。
需要改变取景时双击相机关键帧。镜头间带 `CUT` 的键控制换位，移动它时请同步调整黑场。

1. 预览场景后，选择 **Add track → FPP**，滤镜选择 **Output**，参数选择 **FadeToBlack**。
2. 在前一个镜头末尾把值从 0 逐渐升到 1。为切换前后各留一个值为 1 的键，期间插入下一个 CAMERA 镜头的 CUT。
3. 在新镜头开头把值从 1 降回 0。删除这条轨道即可取消黑场。

默认值 0 保留原色，1 为全黑。这个通道在 SDK 预览和 PNG 导出读回颜色时生效，
保留 Alpha，独立于场景曝光和时域历史。单独使用引擎的 MovieAppState 时仅播放核心轨道，
游戏内需要自行同步遮罩和景深。

## 逐光样片与后处理

在 TestForest 右击 `assets/Movies/FirstLight/FirstLight.j3o`，选择 **Open in Cinematics**。
电影引用同目录的 `Stage.j3o`。如需在视口修改路径，另用 SceneComposer 打开 Stage。
先点 **Render preview** 获取已安装滤镜，再点 **Add track → FPP** 选择滤镜和参数。
同类滤镜按出现顺序区分，第二个名称带 [2]。默认第 0 帧记录原值，选中轨道后在目标帧添加或编辑关键帧。
浮点数线性插值，整数取整，开关按帧跳变，颜色按 RGBA 分通道。可以在目标键勾选保持前值，或将整轨设为 STEP。
回到首个键之前会恢复原值。未安装的滤镜会在预览提示，导出会报告缺失的参数。
范围包括可读写的标量和颜色、部分 HDR 滤镜持久化的标量。纹理和需要多参数联动的接口暂不支持。

**Output & WAV** 保存画幅和可选项目相对 WAV 路径。建议使用 16 位 PCM，文件上限 64 MiB。
播放按时间线校准，暂停和关闭会释放声音。PNG 序列不含音轨。暂时没有多轨混音和直接视频导出。
默认输出 1920 × 1080。电影文档保留核心 v1 轨道，额外写入后处理、声音路径和画幅信息。
使用旧版编辑器另存可能丢失这些扩展。

## Java 游戏中播放

在游戏更新线程使用与电影匹配的场景根节点。保持绑定节点的名称和顺序不变。

```java
// 第一步：载入舞台，已经挂在场景中的舞台直接复用。
Spatial stage = assetManager.loadModel("Movies/FirstLight/Stage.j3o");
rootNode.attachChild(stage);
// 第二步：让交互草接收角色节点的控制器。游戏已有交互场时复用它。
stateManager.attach(new FoliageInteractionState(stage));
// 第三步：读取时间线，暂停与电影争用相机的游戏控制器。
MovieAppState shot = MovieAppState.load(assetManager, "Movies/FirstLight/FirstLight.j3o", stage, cam);
shot.suspend(flyCam::isEnabled, flyCam::setEnabled);
stateManager.attach(shot);
shot.play();
// 第四步：自然结束会恢复摄像机和受控对象。中途用 shot.stop() 跳过。
// 不再复用时调用 stateManager.detach(shot)。
```

MovieAppState 继承 Cinematic。引擎直接读取角色、相机、动画图和路径。
SDK 预览在独立视口中加载已保存的 WorldSettings，按需自动连接交互草。
FPP 扩展与 WAV 播放由 SDK 管理。独立游戏需要另行同步后处理和音频。

## 打开入口 / Entry points

- **Window → Cinematics**：打开电影编辑器，在工具栏点击链条图标
  **Bind current saved scene**，引用当前 Viewer 中已经保存的场景。
- 在 Projects 文件树中右键 J3O，选择 **Open in Cinematics**。
  普通场景会创建一个引用它的新序列；电影序列 J3O 会恢复原序列。
- 文件夹图标 **Open movie J3O** 可打开已有电影文档，再选择其源项目的
  assets 目录。电影文档仍使用 `.j3o` 扩展名。

源场景和电影文档是两个文件。先保存场景，再 Bind；Viewer 尚未保存的编辑
不会进入离线预览。更换源场景前请保存电影文档。窗口关闭前会询问是否放弃
未保存的修改；导出期间必须先取消或完成导出。

The editor references a saved scene. It never writes the source scene. Save the
movie to a separate J3O; source-scene overwrite is rejected by the UI. Reopening
a movie requires the same project assets. Keep source hierarchy stable: target
paths contain child indices and escaped names, and mismatches produce an error.

## 制作第一个镜头 / First shot

1. 打开并保存场景，通过上述任一入口绑定。等待状态栏显示 Scene ready。
2. 设置 FPS 和 Frames。默认 24 FPS、240 帧，即 10 秒。帧号从 0 开始；
   Frames=240 时最后一帧是 239。已有关键帧超出新范围时不允许缩短范围。
3. 点击 **Add track**，选择 CAMERA，取名 Camera。
4. 在 SDK Viewer 调整相机位置和朝向，在电影编辑器设置 Frame=0。
5. 选中 Camera 轨道，在 **Keyframes** 页签点击 **Capture key**。
6. 移动 Viewer 相机，设置 Frame=72，再 Capture key。
7. 在 **Timeline** 拖动标尺或改变 Frame 查看镜头。点击播放三角形预览；
   再点一次暂停。停止图标回到第一帧。
8. 选中 Keyframes 表中的关键帧，点击 **Edit key**，可编辑位置、欧拉角、
   FOV、Near/Far。勾选 **Cut at this frame**，该帧会硬切到新机位；
   切换前保持上一机位。未勾选时为平移、SLERP 旋转和 FOV 的线性插值。
9. 时间线上的菱形可拖到其他帧。已有关键帧不会被拖动操作覆盖。
   Undo/Redo 支持轨道、关键帧和设置修改。长轨道名称缩略，悬浮显示完整内容。
10. 点击磁盘图标 **Save movie J3O**，保存独立电影文档。

The timeline is frame based. Camera cuts are properties of the destination camera
key, not a second competing camera track. One active camera track is permitted.
Camera Capture reads the SDK Viewer camera; editing a key uses ordinary position,
Euler-angle and FOV controls rather than asking for quaternion components.

## 轨道类型 / Track types

| 类型 | 用途 | 关键帧行为 |
| --- | --- | --- |
| CAMERA | 最终输出相机 | 位置、旋转、FOV、裁剪面和硬切标记 |
| PATH | 角色、物体或输出相机的世界空间路径 | 按路径长度百分比和缓动控制进度，路径点单独编辑 |
| TRANSFORM | 场景物体局部变换 | 位置、旋转、缩放；Capture 读取绑定场景的 Viewer 物体 |
| CLIP | 直接播放角色动画片段 | 选择片段、起始秒数、速度；播放到末尾保持最终姿态 |
| FLOAT | 动画行为图 Float 参数 | 按时间插值，或切换 STEP |
| BOOLEAN | 动画行为图 Bool 参数 | 关键帧处切换并保持 |
| TRIGGER | 动画行为图单次事件 | 仅在事件帧触发一次；倒回后重放会重新触发 |

**Target** 从源场景节点下拉选择。CLIP 应选带 AnimComposer 和片段的节点。
FLOAT/BOOLEAN/TRIGGER 应选已经保存动画行为图的节点，其参数通过下拉选择。
同一个 Composer 使用 CLIP 或行为图参数驱动二选一，避免两套播放逻辑争用。
同一种参数/对象绑定不能创建两条竞争轨道。

参数轨道控制动画编辑器保存的通用行为图，包含其 Layer；并非写死 Aim/Fire。
例如给 IsAiming 建 BOOLEAN 轨道，给 Shot 建 TRIGGER 轨道，就可以在镜头里
安排瞄准和开枪的时刻。动画编辑器负责动作规则；电影编辑器负责动作发生的时间。

Empty tracks contribute nothing. A PATH with points but no keys holds its start.
Before a track's first key, it contributes
nothing; after its last key it holds the last value. Boolean, trigger and clip
tracks do not interpolate between keys. Clip time advances from its latest key
and clamps at the clip end; add another key to restart or change clips.

## 角色路线和跟拍 / PATH

1. 在场景副本中加入 Jaime，保存后在 3D Viewer 打开，绑定到 Cinematics。
   停用会接管角色位置的物理或移动控制器。PATH 直接控制变换，不要求地形碰撞体、
   PathControl 或动画状态机。
2. **Add track → PATH**，在 **Find node** 搜索 Jaime。**Target** 选角色移动根节点。
   **Path → Path options** 默认使用 CATMULL_ROM 和 TANGENT，沿路径正向调整朝向。
   模型前向与 +Z 不一致时调整 **Heading offset (degrees)**。KEEP 保留原朝向。
3. **Follow terrain** 选 JungleTerrain。每帧按世界 XZ 采样未旋转的 TerrainQuad，
   最终 Y 等于地面高度加 **Height above ground**。角色保持直立。路线需在地形范围内，
   地形不能是移动目标或其子节点。改回 **Free XYZ** 即可使用路径点的世界 Y。
4. 点 **Edit in Viewer**，在地形上单击添加点。拖动菱形移动，Shift 单击空处在
   选中点之后插入，Alt 单击点删除。青色箭头表示路径正向，黄色菱形表示当前进度。
   自由模式的首点落在相机前方 10 个单位，后续点落在穿过选中点且面向镜头的平面，
   Ctrl 拖动调整高度。再次点 **Edit in Viewer** 恢复普通选择。辅助线仅在 Viewer 中显示。
5. **Path** 表格可用 **Add XYZ**、**Edit point**、**Delete** 和上下箭头精确编辑或重排。
   **Capture point** 读取绑定场景中目标或 Viewer 相机的世界位置。曲线可切换为 LINEAR
   或 BEZIER。选中贝塞尔锚点后可拖动紫色手柄，也可在 **Edit point** 里取消对应的
   Auto，输入相对锚点的偏移量。重新勾选 Auto 恢复自动手柄。每条路径最多 4096 个点。
6. 新轨道在首尾帧设置 0% 和 100%（单帧序列只有 0%）。拖动时间线并点 **Progress key**
   设置沿路线的距离百分比。自由模式按三维长度，贴地模式按水平长度，曲线长度为近似值。
   **Ease to next key** 控制离开当前关键帧的速度。可用 LINEAR 匀速、EASE_IN 加速、
   EASE_OUT 减速或 SMOOTH 平滑起停。轨道 **Interpolation → STEP** 会保持到下一关键帧，
   切回 LINEAR 恢复逐段缓动。没有点时路径不生效。
7. 以 24 FPS、241 帧为例，设第 0 和 48 帧均为 0%，第 48 帧选 EASE_IN，
   第 120 帧为 50% 并选 EASE_OUT，第 192 和 240 帧均为 100%。这样前后各停留
   2 秒，中间 6 秒跑完。给带 AnimComposer 的节点加 CLIP，在第 48 帧开始 Run，
   按片段长度重复添加关键帧，最后切换眺望动作。已有动画行为图也可改用 FLOAT 和 TRIGGER。
8. 再加一条 PATH，勾选 **Output camera**。用 **Capture point** 记录几个机位，
   在 **Path options → Orientation** 选 LOOK_AT，指定 Jaime 根节点作为 **LOOK_AT target**，
   用 **Aim above target** 调整视线高度。镜头有独立进度，跟踪使用角色同一帧的最终位置。
   可同时使用 CAMERA 设置 FOV 和裁剪面。PATH 生效时接管机位，KEEP 保留 CAMERA 的旋转。
9. 保存为独立电影 J3O。旧电影可直接打开。含 PATH 的文件需要支持该轨道的编辑器。
   同一物体只能有一条 PATH 或 TRANSFORM，输出相机只能有一条 PATH。
   移除 PATH 可恢复原有位置控制。撤销、切换目标或关闭源场景会结束 Viewer 路径编辑。

## 输出 / Frame sequence export

1. 点击导出图标 **Export PNG sequence**。
2. 设置宽高、First frame、Last frame inclusive、Warm-up frames。
   默认 1920×1080，预热 16 帧；尺寸范围 16..8192，总量不超过 32 MP。
3. 选择新的输出目录。已有目标帧或 `movie-settings.txt` 时拒绝导出，
   防止覆盖原始输出。
4. 输出 `frame-000000.png` 等 **SDR PNG** 和 `movie-settings.txt`。
   manifest 记录帧率、范围、尺寸、预热和取消状态。
5. 重渲染指定区间时，选择新的目录并设置相同帧率、尺寸、预热、场景和资源。
   导出器先从 0 帧运行到该区间，避免丢失早先的动画状态和时间历史。
6. Cancel 在当前帧完成后停止，已完成的 PNG 保留。编码失败的临时帧不会
   作为完整 PNG 发布。使用导入图片序列的剪辑软件，按 manifest 的 FPS 合成视频。

Rendering uses fixed `1/FPS` simulation steps, not the machine's realtime FPS.
Warmup renders frame 0 repeatedly before the sequence, holding authored start pose.
This stabilizes effects that accumulate a stationary start view. Output is serial,
with bounded pending requests and one frame encoded at a time. Preview uses a
separate 960×540 SDR context and may play slower than realtime to avoid skipping
frames. Export closes the cached preview first and uses the requested output size.
Idle preview waits for requests instead of continuously rendering. Closing the
editor releases its private render context. SDK Viewer assets are not shared with
that context, preventing cross-context GPU ownership conflicts.

## 当前范围 / Limits

- 本次没有加入“制作级画质控制”。没有新增引擎着色或 FrameGraph 算法。
- 当前有相机、节点、路径、动画与 FPP 轨道，支持单个 WAV 试听。没有多序列嵌套、EXR/AOV。
- CAMERA 的位置插值为线性，旋转为 SLERP。曲线运镜可用输出相机 PATH。
  在绑定场景的 AWT Viewer 中可直接编辑，其他输入环境可用 Path 表格编辑。
- 自动验证覆盖轨道姿态/行为图重放和简单场景输出的一致性。
  任意自定义 Control、物理、随机粒子、异步资源/GI 流式加载不保证可倒放或
  逐字节重现。此类内容需要固定种子、可重置模拟或先做缓存；预热不是这些问题的通用替代。
- 预览独立加载已保存场景及其 WorldSettings；不会复制 Viewer 的临时编辑器设置。
  要比较 Viewer 与导出，先保存 WorldSettings 并使用相同渲染路径和后处理。
- 新模块功能仍需用户构建 SDK 后进行完整菜单、真实项目和多窗口验收。
  隔离测试成功不代表 SDK 产品已构建、安装或启动。

## 开发验证 / Developer verification

在 SDK 根目录运行：

```powershell
./tools/verify-cinematics.ps1 -JdkHome 'C:/path/to/jdk-25' -Native -Backend Vulkan
./tools/verify-cinematics.ps1 -JdkHome 'C:/path/to/jdk-25' -Native -Backend OpenGL -Ui
```

需已有当前 SDK/引擎依赖 JAR。此命令只定向编译电影模块和诊断类，不构建或
启动 SDK。依次执行两条命令。`-Native` 创建指定后端的隔离上下文，验证角色和相机运动、
回拖、辅助线、跟踪、实际 PNG、取消、重渲染、关闭和闲置 CPU。省略 `-Backend`
时沿用预览后端选择。`-Ui` 打开短暂 Swing 测试窗口，验证搜索、拖动、撤销重做及图标。
受限环境可用 `-NativeLibraryDirectory` 指向已有的匹配 native 库目录，禁止重复解压。
注册检查会执行 NetBeans 注解处理器，检查 J3O 右键动作的生成 layer。
