# 在动画编辑器配置 Rig / IK

打开角色 J3O 的 **Animation editor**，在上方选择包含目标骨架的 Composer。原有的状态图、参数、混合、过渡和动画层仍可使用。切到 **Rig / IK** 后，左侧是骨骼树，中间是 3D 预览和按执行顺序排列的约束，右侧是所选约束的属性及实时参数。

## 让一只手跟随目标

1. 在左边选末端关节，例如 `LeftHand`，点 **+ Two Bone**。编辑器从当前姿态推断上臂、前臂和手，检查右侧 **Root / Mid / Tip**。可以把树中的关节拖到对应字段。悬停查看完整路径。
2. 拖动绿色 **Target** 改变末端目标，拖动紫色 **Pole** 改变肘部朝向。拖动沿屏幕平面进行。要精确控制深度，旋转视角再拖或直接编辑 XYZ。**Auto Pole** 按当前姿态重算弯曲方向，**Align to tip** 把目标对到当前末端。
3. **Target space** 默认选 **MODEL**。需要跟随已有节点时选 **NODE**，从 SceneExplorer 拖到 **Target** 字段，或点旁边的选择按钮。此时 XYZ 和角度表示相对目标的偏移。**WORLD** 使用世界坐标。**Pole / Hint** 留空时使用骨架模型坐标。
4. **Position weight** 默认 1，**Rotation weight** 默认 0。要同时对齐方向，设后者为 1。**Keep offset** 保留激活时的相对姿态。**Stretch** 默认关闭，手够不到时保持骨长。
5. **Weight source** 留空时使用常量 **Weight**。也可以选 Parameters 中的 Boolean 或 Float，例如 `IsReaching`。Boolean 为真时启用，Float 限定在 0 到 1 范围内，再乘常量权重。默认淡变时间为 0.15 秒。**Apply preview** 后在右下角切换实时参数，检查 Idle 和 Run。预览中的 Boolean 初始关闭，游戏读取保存的参数默认值。
6. 用上下箭头调整顺序。先执行会移动目标的约束，再执行读取它的约束。若目标挂在它自己控制的骨骼下，先改挂点。动画层和根运动先于 IK，贴地的骨盆补偿在各条链求解前统一计算。
7. 用 **Ctrl+Z / Ctrl+Y** 撤销和重做。**Save J3O** 保存角色或场景。取消勾选可临时停用，删除全部约束并保存可移除 IK。**Reset constraint** 根据当前末端重新创建该条配置。

## 运行时挂接的道具

在 **SLOT** 模式填槽名 `Prop` 和 **Marker path**，例如 `Handle` 或 `Mount/Handle`。游戏把唯一名为 `Prop` 的对象挂在当前 Composer 所在子树下即可自动找到它。目标缺失或同名对象不唯一时会淡出。道具换成同样命名的新实例后会重新解析。

用 **Preview prop** 选临时挂接关节，再选项目中的道具 J3O。**Clear prop** 清除它。重新应用预览会重建预览场景，需要重新选择临时道具。临时实例不会写入角色。

## Java 加载

在应用更新线程内加载并挂到场景。首次逻辑更新时，AnimComposer 自动初始化求解器。如果保存了状态图且没有手动选择其他动作，引擎也会启动该图。

```java
Spatial actor = assetManager.loadModel("Models/Actor.j3o");
rootNode.attachChild(actor);
```

固定节点和可按名称找到的道具不需要额外代码。游戏独立创建且不在角色子树中的对象，可在装备和移除时分别提供或解除引用。以下代码假设 Composer 在角色根节点，嵌套模型要取编辑器中所选的实际节点。

```java
AnimComposer composer = actor.getControl(AnimComposer.class);
composer.bindRigTarget("Prop", accessory);
// 卸下时恢复自动按名称查找
composer.bindRigTarget("Prop", null);
```

每个实例有独立的权重、缓存、临时绑定和求解状态。通过 AssetLinkNode 链接角色时，修改后的 Rig 及驱动它的状态图会随该场景保存，源模型保持原样。源骨架结构改变后请重新绑定。可在逻辑更新后读取 `composer.getRigIssue()` 检查缺失目标或依赖问题。

## 其他约束和预设

- **+ Look At / Aim** 让所选关节的局部轴朝向目标，可设最大角度。**+ FABRIK** 支持较长的骨骼链，按需要把 Root 设为更高的祖先。
- **GROUND** 用于 Two Bone 的脚踝约束。选择独立且可射线检测的地面分支，默认路径为 `../Ground`。场景以 Y 轴为上，脚部抬起判定以骨架模型原点为参考。设置鞋底高度、射线距离和抬脚阈值。锁定半径和骨盆最大下降量默认都是 0，需要时按世界单位调高。地面法线的旋转跟随使用 **Rotation weight**。
- **Export Rig** 可将当前定义保存为一个新的 `CharacterRig.j3o` 文件。**Import Rig** 把预设复制到当前草稿，检查骨架路径、目标路径和参数后再保存角色。修改预设不会改变已导入的角色。预设通过 Rig 页签读取，游戏用 `loadModel` 加载保存好的角色或场景。
- 当前使用动画骨架求解。若其他物理控制器也会写同一段骨骼，请先停用对应 IK 约束。
