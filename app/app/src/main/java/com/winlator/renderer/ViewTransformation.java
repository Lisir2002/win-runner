package com.winlator.renderer;

/** 虚拟桌面坐标与视图坐标之间的唯一映射，由渲染、触控与光标共用。 */
public class ViewTransformation {
    public int originX;
    public int originY;
    public int viewOffsetX;
    public int viewOffsetY;
    public int viewWidth;
    public int viewHeight;
    public float aspect = 1f;
    public float sceneScaleX = 1f;
    public float sceneScaleY = 1f;
    public float sceneOffsetX;
    public float sceneOffsetY;

    /** outer 为可用区域尺寸，inner 为虚拟桌面尺寸；origin 为可用区域在视图中的左上角。 */
    public void update(int outerWidth, int outerHeight, int innerWidth, int innerHeight) {
        aspect = Math.min((float)outerWidth / innerWidth, (float)outerHeight / innerHeight);
        if (aspect <= 0f || Float.isNaN(aspect) || Float.isInfinite(aspect)) aspect = 1f;
        viewWidth = (int)Math.ceil(innerWidth * aspect);
        viewHeight = (int)Math.ceil(innerHeight * aspect);
        viewOffsetX = (int)((outerWidth - innerWidth * aspect) * 0.5f);
        viewOffsetY = (int)((outerHeight - innerHeight * aspect) * 0.5f);

        sceneScaleX = (innerWidth * aspect) / outerWidth;
        sceneScaleY = (innerHeight * aspect) / outerHeight;
        sceneOffsetX = (innerWidth - innerWidth * sceneScaleX) * 0.5f;
        sceneOffsetY = (innerHeight - innerHeight * sceneScaleY) * 0.5f;
    }

    public float toVirtualX(float viewX) {
        return (viewX - originX - viewOffsetX) / aspect;
    }

    public float toVirtualY(float viewY) {
        return (viewY - originY - viewOffsetY) / aspect;
    }

    public float toViewX(float virtualX) {
        return originX + viewOffsetX + virtualX * aspect;
    }

    public float toViewY(float virtualY) {
        return originY + viewOffsetY + virtualY * aspect;
    }
}