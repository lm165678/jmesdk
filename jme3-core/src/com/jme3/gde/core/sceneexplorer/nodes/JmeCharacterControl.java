/*
 *  Copyright (c) 2009-2016 jMonkeyEngine
 *  All rights reserved.
 * 
 *  Redistribution and use in source and binary forms, with or without
 *  modification, are permitted provided that the following conditions are
 *  met:
 * 
 *  * Redistributions of source code must retain the above copyright
 *    notice, this list of conditions and the following disclaimer.
 * 
 *  * Redistributions in binary form must reproduce the above copyright
 *    notice, this list of conditions and the following disclaimer in the
 *    documentation and/or other materials provided with the distribution.
 * 
 *  * Neither the name of 'jMonkeyEngine' nor the names of its contributors
 *    may be used to endorse or promote products derived from this software
 *    without specific prior written permission.
 * 
 *  THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 *  "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED
 *  TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 *  PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 *  CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 *  EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 *  PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 *  PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 *  LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 *  NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 *  SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.jme3.gde.core.sceneexplorer.nodes;

import com.jme3.bullet.collision.shapes.CollisionShape;
import com.jme3.bullet.control.CharacterControl;
import com.jme3.bullet.objects.PhysicsCharacter;
import com.jme3.gde.core.icons.IconList;
import com.jme3.gde.core.scene.CharacterCapsule;
import com.jme3.math.Vector3f;
import java.awt.Image;
import org.openide.loaders.DataObject;
import org.openide.nodes.Sheet;

/**
 *
 * @author normenhansen
 */
@org.openide.util.lookup.ServiceProvider(service=SceneExplorerNode.class)
@SuppressWarnings({"unchecked", "rawtypes"})
public class JmeCharacterControl extends JmeControl {

    private static Image smallImage = IconList.player.getImage();
    private CharacterControl geom;

    public JmeCharacterControl() {
    }

    public JmeCharacterControl(CharacterControl spatial, DataObject dataObject) {
        super(dataObject);
        getLookupContents().add(this);
        getLookupContents().add(spatial);
        this.geom = spatial;
        control = spatial;
        setName("CharacterControl");
    }

    @Override
    public Image getIcon(int type) {
        return smallImage;
    }

    @Override
    public Image getOpenedIcon(int type) {
        return smallImage;
    }

    @Override
    protected Sheet createSheet() {
        Sheet sheet = super.createSheet();
        Sheet.Set set = Sheet.createPropertiesSet();
        set.setDisplayName("CharacterControl");
        set.setName(CharacterControl.class.getName());
        CharacterControl obj = geom;//getLookup().lookup(Spatial.class);
        if (obj == null) {
            return sheet;
        }

        // 第一步：勾选 Enabled 参与碰撞。仅编辑模型或由动画驱动时关闭 Simulate Physics。
        // 第二步：在 Physics & effects 点 Play。需要重力和行走时开启 Simulate Physics。
        // 第三步：角色悬空时增加 Capsule bottom Y。Reset 后保存模型或场景。
        var enabled = makeProperty(obj, boolean.class, "isEnabled", "setEnabled", "Enabled");
        enabled.setShortDescription("Register collision during Play. Off disables both collision and simulation.");
        set.put(enabled);
        var simulate = makeProperty(obj, boolean.class, "isSimulationEnabled", "setSimulationEnabled", "Simulate Physics");
        simulate.setShortDescription("When enabled, gravity and walking drive this character during Play. "
                + "Off keeps collision and follows the model. Enabled is required for either mode.");
        set.put(simulate);
        if (CharacterCapsule.supportsOffset(obj)) {
            var offset = makeEmbedProperty(new CharacterCapsule(obj), CharacterCapsule.class,
                    float.class, "getBottomOffsetY", "setBottomOffsetY", "Capsule bottom Y");
            offset.setShortDescription("Local height of the capsule bottom above the model pivot. "
                    + "Increase to lower floating feet after landing. In collision-only mode the model stays put.");
            set.put(offset);
        }
        set.put(makeProperty(obj, Vector3f.class, "getPhysicsLocation", "setPhysicsLocation", "Physics Location"));

        PhysicsCharacter character = obj.getCharacter();
        
        set.put(makeEmbedProperty(character, PhysicsCharacter.class, CollisionShape.class, "getCollisionShape", "setCollisionShape", "Collision Shape"));
        set.put(makeEmbedProperty(character, PhysicsCharacter.class, int.class, "getCollisionGroup", "setCollisionGroup", "Collision Group"));
        set.put(makeEmbedProperty(character, PhysicsCharacter.class, int.class, "getCollideWithGroups", "setCollideWithGroups", "Collide With Groups"));
        
        set.put(makeEmbedProperty(character, PhysicsCharacter.class, float.class, "getFallSpeed", "setFallSpeed", "Fall Speed"));
        set.put(makeEmbedProperty(character, PhysicsCharacter.class, float.class, "getJumpSpeed", "setJumpSpeed", "Jump Speed"));
        set.put(makeEmbedProperty(character, PhysicsCharacter.class, float.class, "getMaxSlope", "setMaxSlope", "Max Slope"));

        var penetration = makeEmbedProperty(character, PhysicsCharacter.class, float.class,
                "getMaxPenetrationDepth", "setMaxPenetrationDepth", "Max Penetration Depth");
        penetration.setShortDescription("Allowed overlap in physics units. A very small value can cause slope drift. "
                + "Try 0.04 on a metre-scale terrain. Check foot contact on flat floors.");
        set.put(penetration);

        sheet.put(set);
        return sheet;

    }

    @Override
    public Class getExplorerObjectClass() {
        return CharacterControl.class;
    }

    @Override
    public Class getExplorerNodeClass() {
        return JmeCharacterControl.class;
    }

    @Override
    public org.openide.nodes.Node[] createNodes(Object key, DataObject key2, boolean cookie) {
        return new org.openide.nodes.Node[]{new JmeCharacterControl((CharacterControl) key, key2).setReadOnly(cookie)};
    }
}
