package com.winlator.renderer.material;

/** 双色渐变壁纸材质，用于类桌面模式在 Wine 窗口下方绘制桌面背景。 */
public class BackgroundMaterial extends ShaderMaterial {
    public final Uniforms uniforms = new Uniforms();

    public static class Uniforms {
        public final Uniform topColor = new Uniform("topColor");
        public final Uniform bottomColor = new Uniform("bottomColor");
    }

    @Override
    protected String getVertexShader() {
        return String.join("\n",
            "in vec2 position;",
            "out vec2 vUV;",

            "void main() {",
                "vUV = vec2(position.x, position.y);",
                "gl_Position = vec4(2.0 * position.x - 1.0, 1.0 - 2.0 * position.y, 0.0, 1.0);",
            "}"
        );
    }

    @Override
    protected String getFragmentShader() {
        return String.join("\n",
            "precision mediump float;",

            "uniform vec3 topColor;",
            "uniform vec3 bottomColor;",
            "in vec2 vUV;",

            "layout(location = 0) out vec4 outFragColor;",

            "void main() {",
                "outFragColor = vec4(mix(topColor, bottomColor, vUV.y), 1.0);",
            "}"
        );
    }
}