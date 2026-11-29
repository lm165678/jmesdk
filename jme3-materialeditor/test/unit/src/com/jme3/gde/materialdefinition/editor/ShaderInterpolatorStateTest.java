package com.jme3.gde.materialdefinition.editor;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class ShaderInterpolatorStateTest {

    public static void main(String[] args) {
        ShaderInterpolatorStateTest test = new ShaderInterpolatorStateTest();
        test.corruptLayoutsKeepMaterialOpen();
        test.persistentReadersAndBindings();
        System.out.println("SHADER_INTERPOLATOR_METADATA_PASS");
    }

    @Test
    public void corruptLayoutsKeepMaterialOpen() {
        for (String broken : List.of(
                "channels=1\nchannel.0.id=uv\nchannel.0.name=UV\n",
                "channels=1\nchannel.0.id=builtin.position\nchannel.0.name=UV\nchannel.0.type=vec2\n",
                "channels=1\nchannel.0.id=uv\nchannel.0.name=gl_UV\nchannel.0.type=vec2\n",
                "readers=1\nreader.0.x=1\nreader.0.y=1\n",
                "readers=2\nreader.0.id=r\nreader.0.x=1\nreader.0.y=1\n"
                        + "reader.1.id=r\nreader.1.x=5\nreader.1.y=5\n",
                "bindings=1\nbinding.0.channel=c\nbinding.0.reader=r\n")) {
            ShaderInterpolatorState state = ShaderInterpolatorState.decode(encodeRaw("version=2\n" + broken));
            assertTrue(state.channels().isEmpty());
            assertTrue(state.readers().isEmpty());
            assertTrue(state.bindings().isEmpty());
        }
    }

    @Test
    public void persistentReadersAndBindings() {
        ShaderInterpolatorState state = new ShaderInterpolatorState();
        var uv = new ShaderInterpolatorState.Channel("uv", "UV", "vec2", "VertexUV", "coord");
        var reader = new ShaderInterpolatorState.Reader("one", 12, 24);
        var next = new ShaderInterpolatorState.Reader("two", 36, 48);
        var map1 = new ShaderInterpolatorState.Binding("Sample1.uv=VertexUV.coord", uv.id(), reader.id());
        var map2 = new ShaderInterpolatorState.Binding("Sample2.uv=VertexUV.coord", uv.id(), next.id());
        var depth = new ShaderInterpolatorState.Binding("Node.depth=gl_FragCoord.z", ShaderInterpolatorState.DEPTH_ID, next.id());
        state.channels().add(uv);
        state.readers().addAll(List.of(reader, next));
        state.bindings().addAll(List.of(map1, map2, depth, map1,
                new ShaderInterpolatorState.Binding("Stale.uv=Missing.coord", "missing", reader.id())));
        ShaderInterpolatorState reloaded = ShaderInterpolatorState.decode(state.encode());
        assertEquals(List.of(uv), reloaded.channels());
        assertEquals(List.of(reader, next), reloaded.readers());
        assertEquals(List.of(map1, map2, depth), reloaded.bindings());
    }

    private static String encodeRaw(String layout) {
        return Base64.getEncoder().encodeToString(layout.getBytes(StandardCharsets.UTF_8));
    }
}
