#import "Common/ShaderLib/GLSLCompat.glsllib"

#ifdef DIRECT_SELECTION
    uniform vec4 m_SelectionColor;
#endif

#ifdef HAS_COLORMAP
    uniform sampler2D m_ColorMap;
    uniform float m_AlphaDiscardThreshold;
    varying vec2 texCoord1;
#endif

void main() {
    #ifdef HAS_COLORMAP
        if (texture2D(m_ColorMap, texCoord1).a < m_AlphaDiscardThreshold) {
            discard;
        }
    #endif
    #ifdef DIRECT_SELECTION
        gl_FragColor = m_SelectionColor;
    #else
        gl_FragColor = vec4(1.0);
    #endif
}
