#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec2 SceneJitter;
out vec4 vertexColor;
out vec2 texCoord;
void main() {
    gl_Position=ProjMat*ModelViewMat*vec4(Position,1.0);
    // Layer separation is geometry, not a view-dependent depth bias.
    // Match the scene depth's subpixel projection under ITT temporal antialiasing.
    gl_Position.xy+=SceneJitter*gl_Position.w;
    vertexColor=Color;
    texCoord=UV0;
}
