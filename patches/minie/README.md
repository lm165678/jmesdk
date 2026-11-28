# Minie 9.0.3 collision serialization

The upstream BSD licenses are retained in CompoundCollisionShape.java and
MeshCollisionShape.java.
The source comes from com.github.stephengold:Minie:9.0.3.

Original binary SHA-256
5BE4008A804F4A1FEA5AA1437FA2C913A23FA29A381F0F31702EC1F57936E205

Original sources SHA-256
A61E04A48A3119FCDA5115A13C34765AEA05E198AD007690BE5A12E493C9C109

Compound children serialize their effective scale. During read, applying the
parent scale multiplies those children a second time. The patch restores each
child's saved scale after Bullet updates the parent and offsets, then refreshes
the compound AABB. It also refreshes mesh BVH wrappers after compound scaling,
because Bullet may replace the native BVH while the Java wrapper still points
to the previous allocation.

MeshCollisionShape now retains its current BVH wrapper when scaling leaves the
native BVH address unchanged. A deserialized BVH wrapper owns its allocation;
replacing it unconditionally with an untracked view lets garbage collection free
the still-attached native BVH. That caused save crashes in large loaded scenes,
including TestScene2. A genuinely rebuilt BVH still receives a fresh view, while
the old Java-owned allocation remains valid until its owner is no longer used.
Default BVH serialization and physics shapes are unchanged.

Cloning is a separate path used by AssetManager.loadModel. Its native compound
already has the saved scale when children are attached, so their stored local
offsets must be scaled during attachment. This preserves offset meshes such
as a Quad whose pivot is at one corner.

第一步：按正常流程构建 SDK，copyBaseLibs 与 copyProjectLibraries 使用同一个修正的
Minie JAR，分别供编辑器和项目库使用。补丁源代码由 compileMinieFix 定向编译。
第二步：用新 SDK 打开场景并检查碰撞视图。已保存错误缩放的形体需要重新 Rebuild
后保存，文件本身无法可靠区分原本很薄的形体与历史重复缩放。
第三步：游戏运行依赖也使用修正的 Minie。直接从 Maven 引用原始 9.0.3 的外部项目
需替换该依赖。J3O 类名和字段保持与原 Minie 兼容。

Regression entry point is tools/tests/CollisionShapeRoundTripSmoke.java.
Compile it and this patched source into an isolated directory with the existing
SDK runtime JARs, place that directory first on the test classpath, and run with
the bundled bulletjme native library. The test covers four successive J3O cycles,
native rigid-body bounds at mass 0 and 3, direct and compound box/sphere/capsule/
hull/mesh shapes, and CharacterControl capsule scale, radius and height.
Static triangle meshes are tested at mass 0. The regression uses default BVH
serialization. Native Windows coverage uses Libbulletjme 22.0.3.
Tests also exercise Spatial.clone and ordinary AssetManager.loadModel in each
round, and compare collision geometry as well as native bounds. Mesh broadphase
AABBs can tighten their margin on clone, so the vertex comparison uses a strict
tolerance while native mesh extents allow that padding difference.

Additional regression: tools/tests/CollisionBvhOwnershipSmoke.java. It forces
garbage collection after unchanged and genuine scale changes, verifies attached
and detached BVH ownership, and retains ordinary BVH serialization. Optional
arguments are an asset root, J3O key and disposable output directory; that mode
round-trips the complete scene three times, checking all control counts, rigid
body masses/scales/bounds, mesh-shape counts and unchanged source/registry hashes.
Compile both patched classes with --release 8 and put them first on the isolated
test classpath; the SDK's patchedMinie task excludes both original class entries.
