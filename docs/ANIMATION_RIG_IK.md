# 在动画编辑器配置 Rig / IK

打开角色 J3O 的 **Animation editor**，在上方选择包含目标骨架的 Composer。原有的状态图、参数、混合、过渡和动画层仍可使用。切到 **Rig / IK** 后，左侧是骨骼树，中间是 3D 预览和按执行顺序排列的约束，右侧是所选约束的属性及实时参数。

## 导入角色与碰撞

1. 右键源模型打开 **Convert to J3O**。默认 ufbx 导入器按 FBX 声明的单位换算成米，无需单独勾选。旧 J3O 不会自动重新导入。若源 FBX 的单位声明本身有误，请先核对导出设置。
2. 勾选 **Generate collision**，选择 **Mesh / automatic character**。**One root CharacterControl** 默认勾选，适用于身体、头盔、手持道具等分为多套蒙皮的同一个角色。同源蒙皮共享骨架和动画轨道，独立骨架仍分开，角色根节点只带一个物理控制器。取消勾选可为各个蒙皮节点分别生成控制器。**Separate collision bodies** 仅管静态网格，Box 和 Sphere 不使用角色选项。
3. 单根模式将整个模型视为一个角色，静态配件跟随角色移动。若一个文件还包含独立的静态环境，建议拆分角色与环境，或取消单根模式。已有物理控制器不会被替换。若子节点已有物理控制器，会跳过新增根控制器，仍可为独立静态分支生成碰撞。
4. 生成的胶囊根据当前蒙皮姿势估算，用两个等半径球保留脚底与原点的偏移。打开 **Properties → Physics** 检查半径和圆柱高度。重建导入的角色胶囊时会保留底部位置及缩放。
5. 转换产生的控制器默认停用。选中 **CharacterControl**，打开 **Enabled**，关闭 **Simulate Physics**，点 **Physics & effects → Play**。胶囊跟随模型，能参与碰撞，角色不受重力驱动。打开模拟才会行走、下落。旧文件默认开启模拟。关闭 Enabled 同时关闭碰撞。未进入物理空间时可以直接编辑模型。
6. **Capsule bottom Y** 是胶囊底部相对模型原点的局部高度。模拟落地后鞋底悬空 2 厘米，单位缩放下可将该值增加 0.02。仅碰撞时需自己将模型放在地面附近。也可在模型的 Physics 页调整后点 Rebuild collision。无需中间节点。
7. **Max Penetration Depth** 在 Max Slope 下方。过小会导致斜坡漂移。米制地形可试 0.04，平地需检查下沉。导入器拟合的胶囊进入模拟时会检查初始坡面，临时提高原有过小的默认容差。先 Reset 再保存场景。项目运行时也请使用配套 SDK 的 Minie 库。

```java
// 第一步：从单根模式导出的模型获取控制器。
CharacterControl character = actor.getControl(CharacterControl.class);
if (character != null) {
    // 第二步：角色定位完成后，注册到已初始化的 Minie 物理世界。
    character.setSimulationEnabled(false); // 需要重力时改为 true
    character.setPhysicsSpace(space);
    character.setEnabled(true);
    // 第三步：卸载角色时，再依次调用以下两行。
    // character.setEnabled(false);
    // character.setPhysicsSpace(null);
}
```

## 让双脚自动贴合地面

1. 打开角色 J3O，在 **Rig / IK** 下方点 **+ Foot IK**。如果 Composer 下有不同的腿部骨架，先在左侧点目标骨架的任一关节。以 Paladin 为例，选中 `RightLeg` 时也能添加双脚。
2. 在 **Constraints** 里检查两条腿。左腿应当依次为 `LeftUpLeg → LeftLeg → LeftFoot`，右腿为 `RightUpLeg → RightLeg → RightFoot`。旧 J3O 可能为多个部件分别保存骨架，编辑器会给每套匹配的骨架添加一对约束。已有脚踝约束会保留。**Ctrl+Z** 可一次撤销本次新增的所有约束。
3. 两脚的 **Target space** 已设为 **GROUND**，**Ground Mode** 默认为 **Auto**。如果面板显示 **Linked across … skins**，同一只脚的地面模式和路径会同步到自动生成的其他蒙皮副本。左右脚分别配置。旧资产里指定的地面路径会以 **Custom Node** 打开。
4. 点 **Save J3O**，把角色放在可检测的地面附近。角色逻辑更新时会分别检查双脚处的地面高度和法线。角色单独预览时没有地面就保持动画姿势。进入带地面的场景再检查脚底。整个角色离地过高时，先把角色根节点放到地面附近。
5. 若脚踝名称无法自动识别，分别选择 `LeftFoot` 和 `RightFoot`，点 **+ Two Bone**，检查 **Root / Mid / Tip**，切换 **Target space** 到 **GROUND**。需要跟随坡面时把 **Rotation weight** 设为 1。取消 **Enabled** 或删除对应约束并保存即可停用。

| Ground Mode | 地面来源 |
|---|---|
| Auto | 先尝试已绑定的物理查询，未命中时查场景中的地形和网格。无需填写节点路径。 |
| Terrain | 仅检测地形，适合希望忽略草、石头等网格的角色。 |
| Scene Collision | 检测场景地形和可射线检测的网格，包括台阶、桥面等。 |
| Physics | 使用游戏在 `AnimComposer.setFootGroundQuery(...)` 上绑定的查询，或角色及其父节点上的 `FootGroundQuery` 控制器。未绑定或未命中时释放贴地约束。 |
| Custom Node | 将独立地面分支拖到 **Ground**，或填写相对于 Composer 的路径。默认 `../Ground` 指向同级的 Ground 节点。 |

在 SceneComposer 里点击物理 **Play**，**Auto** 和 **Physics** 可以查询 Minie 世界中启用了碰撞响应的刚体。**Pause** 时使用暂停的物理场景，重置、保存或关闭时解除临时查询。动画编辑器中的独立角色预览没有物理世界。

自动配置会根据腿长估算参数，并在角色缩放时按比例调整。鞋底悬空时减小 **Sole height**，陷入地面时增大。**Ray distance** 决定脚底上下的检测距离，**Lift threshold** 决定抬脚时何时释放贴地。**Lock radius** 抑制站立滑动，**Pelvis drop** 限制两脚高度不同时骨盆的最大下降量。手工添加的约束使用世界单位，锁定和骨盆补偿默认关闭。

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
- **Export Rig** 可将当前定义保存为一个新的 `CharacterRig.j3o` 文件。**Import Rig** 把预设复制到当前草稿，检查骨架路径、目标路径和参数后再保存角色。修改预设不会改变已导入的角色。预设通过 Rig 页签读取，游戏用 `loadModel` 加载保存好的角色或场景。
- 当前使用动画骨架求解。若其他物理控制器也会写同一段骨骼，请先停用对应 IK 约束。
