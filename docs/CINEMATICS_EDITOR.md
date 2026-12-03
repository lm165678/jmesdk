# 电影编辑器 / Cinematics editor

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

Empty tracks contribute nothing. Before a track's first key, it contributes
nothing; after its last key it holds the last value. Boolean, trigger and clip
tracks do not interpolate between keys. Clip time advances from its latest key
and clamps at the clip end; add another key to restart or change clips.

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
- 当前有相机、节点和动画轨道；没有音频剪辑、音画复用、多序列嵌套、EXR/AOV。
- 相机轨迹当前为线性位置插值和 SLERP 旋转，没有贝塞尔曲线编辑器。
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
./tools/verify-cinematics.ps1 -JdkHome 'C:/path/to/jdk-25' -Native -Ui
```

需已有当前 SDK/引擎依赖 JAR。此命令只定向编译电影模块和诊断类，不构建或
启动 SDK。`-Native` 创建隔离 OpenGL 上下文验证实际 PNG、取消、重渲染、关闭
和闲置 CPU；`-Ui` 打开短暂 Swing 测试窗口，验证拖动、撤销重做及图标。
受限环境可用 `-NativeLibraryDirectory` 指向已有的匹配 native 库目录，禁止重复解压。
注册检查会执行 NetBeans 注解处理器，检查 J3O 右键动作的生成 layer。
