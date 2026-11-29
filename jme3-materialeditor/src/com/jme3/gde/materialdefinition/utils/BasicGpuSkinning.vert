#if defined(NUMBEROFBONES) && NUMBEROFBONES > 0 && !defined(SHADER_NODE_BONE_UNIFORM)
    #define SHADER_NODE_BONE_UNIFORM
    uniform mat4 m_BoneMatrices[NUMBEROFBONES];
#endif

void main() {
    modModelPosition = vec4(modelPosition.xyz, 1.0);
    #if defined(NUMBEROFBONES) && NUMBEROFBONES > 0
        {
            mat4 skin = m_BoneMatrices[int(boneIndex.x)] * boneWeight.x
                + m_BoneMatrices[int(boneIndex.y)] * boneWeight.y
                + m_BoneMatrices[int(boneIndex.z)] * boneWeight.z
                + m_BoneMatrices[int(boneIndex.w)] * boneWeight.w;
            modModelPosition = skin * modModelPosition;
        }
    #endif
}
