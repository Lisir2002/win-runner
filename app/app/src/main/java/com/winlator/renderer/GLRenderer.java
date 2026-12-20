package com.winlator.renderer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.opengl.EGL14;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;

import androidx.core.graphics.ColorUtils;

import com.winlator.R;
import com.winlator.core.Bitmask;
import com.winlator.core.Callback;
import com.winlator.core.GPUHelper;
import com.winlator.core.ImageUtils;
import com.winlator.math.Mathf;
import com.winlator.math.XForm;
import com.winlator.renderer.material.BackgroundMaterial;
import com.winlator.renderer.material.CursorMaterial;
import com.winlator.renderer.material.ScreenMaterial;
import com.winlator.renderer.material.WindowMaterial;
import com.winlator.widget.XServerView;
import com.winlator.xserver.Cursor;
import com.winlator.xserver.Decoration;
import com.winlator.xserver.Drawable;
import com.winlator.xserver.ChildDrawable;
import com.winlator.xserver.Pointer;
import com.winlator.xserver.ScreenInfo;
import com.winlator.xserver.Window;
import com.winlator.xserver.WindowAttributes;
import com.winlator.xserver.WindowManager;
import com.winlator.xserver.XLock;
import com.winlator.xserver.XServer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class GLRenderer implements GLSurfaceView.Renderer, WindowManager.OnWindowModificationListener, Pointer.OnPointerMotionListener {
    public final XServerView xServerView;
    private final XServer xServer;
    protected final VertexAttribute quadVertices = new VertexAttribute("position", 2);
    private final float[] tmpXForm1 = XForm.getInstance();
    private final float[] tmpXForm2 = XForm.getInstance();
    private final CursorMaterial cursorMaterial = new CursorMaterial();
    private final WindowMaterial windowMaterial = new WindowMaterial();
    private final BackgroundMaterial backgroundMaterial = new BackgroundMaterial();
    private final ScreenMaterial wallpaperMaterial = new ScreenMaterial();
    private Drawable wallpaperDrawable;
    public final ViewTransformation viewTransformation = new ViewTransformation();
    private final Drawable rootCursorDrawable;
    private int rootCursorHotspotX;
    private int rootCursorHotspotY;
    private final ArrayList<RenderableWindow> renderableWindows = new ArrayList<>();
    private boolean forceWindowsFullscreen;
    private boolean fullscreen = false;
    private boolean toggleFullscreen = false;
    protected boolean viewportNeedsUpdate = true;
    private boolean cursorVisible = true;
    private float cursorScale = 1.0f;
    private int cursorBackColor = 0xffffff;
    private int cursorForeColor = 0x000000;
    private boolean screenOffsetYRelativeToCursor = false;
    private float magnifierZoom = 1.0f;
    private boolean desktopBackgroundEnabled = false;
    private boolean transparentBackground = false;
    private boolean hiddenWindowIdsEnabled = false;
    private int[] hiddenWindowIds = new int[0];
    private int contentBottomInset = 0;
    private boolean taskFocusMode = false;
    private int[] taskFocusWindowIds = new int[0];
    private int focusVirtualX;
    private int focusVirtualY;
    private int focusVirtualW;
    private int focusVirtualH;
    private int focusScreenX;
    private int focusScreenY;
    private int focusScreenW;
    private int focusScreenH;
    protected short surfaceWidth;
    protected short surfaceHeight;
    public final EffectComposer effectComposer = new EffectComposer(this);

    public GLRenderer(XServerView xServerView, XServer xServer) {
        this.xServerView = xServerView;
        this.xServer = xServer;
        rootCursorDrawable = createRootCursorDrawable();

        quadVertices.put(new float[]{
            0.0f, 0.0f,
            0.0f, 1.0f,
            1.0f, 0.0f,
            1.0f, 1.0f
        });

        xServer.windowManager.addOnWindowModificationListener(this);
        xServer.pointer.addOnPointerMotionListener(this);
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GPUHelper.setGlobalEGLContext();

        GLES20.glFrontFace(GLES20.GL_CCW);
        GLES20.glDisable(GLES20.GL_CULL_FACE);

        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glClearColor(11.0f / 255.0f, 17.0f / 255.0f, 24.0f / 255.0f, 1.0f);

        EGL14.eglSwapInterval(EGL14.eglGetCurrentDisplay(), 0);
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        surfaceWidth = (short)width;
        surfaceHeight = (short)height;
        updateViewTransformation(width, height);
        viewportNeedsUpdate = true;
    }

    private void updateViewTransformation(int width, int height) {
        if (width <= 0 || height <= 0) return;
        int availableHeight = Math.max(1, height - contentBottomInset);
        viewTransformation.update(width, availableHeight, xServer.screenInfo.width, xServer.screenInfo.height);
    }

    /** 为底部任务栏预留工作区，渲染视口与触摸坐标使用相同高度。 */
    public int getContentBottomInset() {
        return contentBottomInset;
    }

    public void setContentBottomInset(int insetPx) {
        int value = Math.max(0, insetPx);
        if (contentBottomInset == value) return;
        contentBottomInset = value;
        xServerView.queueEvent(() -> {
            int width = surfaceWidth > 0 ? surfaceWidth : xServerView.getWidth();
            int height = surfaceHeight > 0 ? surfaceHeight : xServerView.getHeight();
            updateViewTransformation(width, height);
            viewportNeedsUpdate = true;
        });
        xServerView.requestRender();
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        if (toggleFullscreen) {
            fullscreen = !fullscreen;
            toggleFullscreen = false;
            viewportNeedsUpdate = true;
        }

        if (effectComposer.hasEffects()) {
            effectComposer.render();
        }
        else drawFrame();
    }

    protected void drawFrame() {
        if (taskFocusMode && focusVirtualW > 0 && focusVirtualH > 0 && focusScreenW > 0 && focusScreenH > 0 && surfaceWidth > 0 && surfaceHeight > 0) {
            if (viewportNeedsUpdate) {
                GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
                viewportNeedsUpdate = false;
            }
            float kx = xServer.screenInfo.width / (float)Math.max(1, surfaceWidth);
            float ky = xServer.screenInfo.height / (float)Math.max(1, surfaceHeight);
            float scaleX = (focusScreenW / (float)focusVirtualW) * kx;
            float scaleY = (focusScreenH / (float)focusVirtualH) * ky;
            float dx = focusScreenX * kx - focusVirtualX * scaleX;
            float dy = focusScreenY * ky - focusVirtualY * scaleY;
            XForm.set(tmpXForm2, dx, dy, scaleX, scaleY);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            renderWindows();
            return;
        }

        if (transparentBackground) {
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
            GLES20.glClearColor(0f, 0f, 0f, 0f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            renderWallpaper();
            applyContentViewport();
        }
        else {
            applyContentViewport();
            GLES20.glClearColor(11.0f / 255.0f, 17.0f / 255.0f, 24.0f / 255.0f, 1.0f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            if (desktopBackgroundEnabled) renderBackground();
        }
        viewportNeedsUpdate = false;

        float pointerX = 0;
        float pointerY = 0;
        float magnifierZoom = !screenOffsetYRelativeToCursor ? this.magnifierZoom : 1.0f;

        if (magnifierZoom != 1.0f) {
            pointerX = Mathf.clamp(xServer.pointer.getX() * magnifierZoom - xServer.screenInfo.width * 0.5f, 0, xServer.screenInfo.width * Math.abs(1.0f - magnifierZoom));
        }

        if (screenOffsetYRelativeToCursor || magnifierZoom != 1.0f) {
            float scaleY = magnifierZoom != 1.0f ? Math.abs(1.0f - magnifierZoom) : 0.5f;
            float offsetY = xServer.screenInfo.height * (screenOffsetYRelativeToCursor ? 0.25f : 0.5f);
            pointerY = Mathf.clamp(xServer.pointer.getY() * magnifierZoom - offsetY, 0, xServer.screenInfo.height * scaleY);
        }

        XForm.makeTransform(tmpXForm2, -pointerX, -pointerY, magnifierZoom, magnifierZoom, 0);

        renderWindows();
        if (cursorVisible) renderCursor();
    }

    @Override
    public void onMapWindow(Window window) {
        xServerView.queueEvent(this::updateScene);
        xServerView.requestRender();
    }

    @Override
    public void onUnmapWindow(Window window) {
        xServerView.queueEvent(this::updateScene);
        xServerView.requestRender();
    }

    @Override
    public void onChangeWindowZOrder(Window window) {
        xServerView.queueEvent(this::updateScene);
        xServerView.requestRender();
    }

    @Override
    public void onUpdateWindowContent(Window window) {
        xServerView.requestRender();
    }

    @Override
    public void onUpdateWindowGeometry(final Window window, boolean resized) {
        if (resized) {
            xServerView.queueEvent(this::updateScene);
        }
        else xServerView.queueEvent(() -> updateWindowPosition(window));
        xServerView.requestRender();
    }

    @Override
    public void onUpdateWindowAttributes(Window window, Bitmask mask) {
        if (mask.isSet(WindowAttributes.FLAG_CURSOR)) xServerView.requestRender();
    }

    @Override
    public void onPointerMove(short x, short y) {
        xServerView.requestRender();
    }

    private boolean isWindowVisibleInCurrentMode(Window window) {
        if (window.isWineShellWindow()) return false;
        boolean hasHiddenFilter = hiddenWindowIdsEnabled && hiddenWindowIds.length > 0;
        if (!taskFocusMode && !hasHiddenFilter) return true;
        Window top = window.getAppTopLevelWindow();
        if (hasHiddenFilter) {
            for (int id : hiddenWindowIds) {
                if (id == top.id) return false;
            }
        }
        if (!taskFocusMode) return true;
        if (taskFocusWindowIds.length == 0) return false;
        for (int id : taskFocusWindowIds) {
            if (id == top.id) return true;
        }
        return false;
    }

    /** 隐藏指定顶层窗口（用于最小化任务），不影响其他窗口渲染。 */
    public void setHiddenWindowIds(int[] windowIds) {
        hiddenWindowIdsEnabled = true;
        hiddenWindowIds = windowIds != null ? windowIds.clone() : new int[0];
        xServerView.queueEvent(this::updateScene);
        xServerView.requestRender();
    }

    public void clearHiddenWindowIds() {
        if (!hiddenWindowIdsEnabled && hiddenWindowIds.length == 0) return;
        hiddenWindowIdsEnabled = false;
        hiddenWindowIds = new int[0];
        xServerView.queueEvent(this::updateScene);
        xServerView.requestRender();
    }

    private void renderBackground() {
        backgroundMaterial.use();
        backgroundMaterial.setUniformColor(backgroundMaterial.uniforms.topColor, 0x1d2f45);
        backgroundMaterial.setUniformColor(backgroundMaterial.uniforms.bottomColor, 0x0b1118);
        quadVertices.bind(backgroundMaterial.programId);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, quadVertices.count());
        quadVertices.disable();
    }

    /** 只显示任务关联的 X11 窗口，并把 focusVirtualRect 等比映射到屏幕上的 focusScreenRect。 */
    public void setTaskFocus(int[] windowIds, Rect virtualRect, Rect screenRect) {
        if (windowIds == null || virtualRect == null || screenRect == null || windowIds.length == 0) {
            clearTaskFocus();
            return;
        }
        taskFocusWindowIds = windowIds.clone();
        focusVirtualX = virtualRect.left;
        focusVirtualY = virtualRect.top;
        focusVirtualW = virtualRect.width();
        focusVirtualH = virtualRect.height();
        focusScreenX = screenRect.left;
        focusScreenY = screenRect.top;
        focusScreenW = screenRect.width();
        focusScreenH = screenRect.height();
        taskFocusMode = true;
        xServerView.queueEvent(() -> {
            viewportNeedsUpdate = true;
            updateScene();
        });
        xServerView.requestRender();
    }

    public void clearTaskFocus() {
        if (!taskFocusMode) return;
        taskFocusMode = false;
        taskFocusWindowIds = new int[0];
        xServerView.queueEvent(() -> {
            viewportNeedsUpdate = true;
            updateScene();
        });
        xServerView.requestRender();
    }

    public boolean isTaskFocusMode() {
        return taskFocusMode;
    }

    public void setDesktopBackgroundEnabled(boolean enabled) {
        if (desktopBackgroundEnabled == enabled) return;
        desktopBackgroundEnabled = enabled;
        xServerView.requestRender();
    }

    public void setTransparentBackground(boolean enabled) {
        if (transparentBackground == enabled) return;
        transparentBackground = enabled;
        xServerView.queueEvent(() -> {
            viewportNeedsUpdate = true;
            GLES20.glClearColor(enabled ? 0f : 11.0f / 255.0f, enabled ? 0f : 17.0f / 255.0f,
                    enabled ? 0f : 24.0f / 255.0f, enabled ? 0f : 1f);
        });
        xServerView.requestRender();
    }

    public void setWallpaperBitmap(Bitmap bitmap) {
        if (bitmap == null) return;
        xServerView.queueEvent(() -> {
            wallpaperDrawable = Drawable.fromBitmap(bitmap);
            viewportNeedsUpdate = true;
        });
        xServerView.requestRender();
    }

    private void renderWallpaper() {
        if (wallpaperDrawable == null) {
            renderBackground();
            return;
        }
        synchronized (wallpaperDrawable.renderLock) {
            Texture texture = wallpaperDrawable.getTexture();
            if (texture == null) {
                texture = new Texture(wallpaperDrawable);
                wallpaperDrawable.setTexture(texture);
            }
            texture.updateFromDrawable();

            wallpaperMaterial.use();
            quadVertices.bind(wallpaperMaterial.programId);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.getTextureId());
            wallpaperMaterial.setUniformInt(wallpaperMaterial.uniforms.screenTexture, 0);
            wallpaperMaterial.setUniformBool(wallpaperMaterial.uniforms.flipY, texture.isFlipY());
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, quadVertices.count());
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            quadVertices.disable();
        }
    }

    private void applyContentViewport() {
        if (fullscreen) {
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
        }
        else {
            int viewportY = contentBottomInset + viewTransformation.viewOffsetY;
            GLES20.glViewport(viewTransformation.viewOffsetX, viewportY,
                    viewTransformation.viewWidth, viewTransformation.viewHeight);
        }
    }

    private void renderCursorDrawable(Drawable drawable, int x, int y) {
        synchronized (drawable.renderLock) {
            Texture texture = drawable.getTexture();
            texture.updateFromDrawable();

            XForm.set(tmpXForm1, x, y, drawable.width * cursorScale, drawable.height * cursorScale);
            XForm.multiply(tmpXForm1, tmpXForm1, tmpXForm2);

            cursorMaterial.setUniformColor(cursorMaterial.uniforms.backColor, cursorBackColor);
            cursorMaterial.setUniformColor(cursorMaterial.uniforms.foreColor, cursorForeColor);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.getTextureId());
            cursorMaterial.setUniformInt(cursorMaterial.uniforms.texture, 0);
            cursorMaterial.setUniformFloatArray(cursorMaterial.uniforms.xform, tmpXForm1);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, quadVertices.count());
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        }
    }

    private void renderWindowDrawable(Drawable drawable, int x, int y, boolean transparent, FullscreenTransformation fullscreenTransformation) {
        synchronized (drawable.renderLock) {
            Texture texture = drawable.getTexture();
            texture.updateFromDrawable();

            if (fullscreenTransformation != null) {
                XForm.set(tmpXForm1, fullscreenTransformation.x, fullscreenTransformation.y, fullscreenTransformation.width, fullscreenTransformation.height);
            }
            else XForm.set(tmpXForm1, x, y, drawable.width, drawable.height);

            XForm.multiply(tmpXForm1, tmpXForm1, tmpXForm2);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.getTextureId());
            windowMaterial.setUniformInt(windowMaterial.uniforms.texture, 0);
            windowMaterial.setUniformFloat(windowMaterial.uniforms.noAlpha, !transparent ? 1.0f : 0.0f);
            windowMaterial.setUniformFloatArray(windowMaterial.uniforms.xform, tmpXForm1);
            windowMaterial.setUniformBool(windowMaterial.uniforms.flipY, texture.isFlipY());

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, quadVertices.count());
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);

            ChildDrawable childDrawable = drawable.getChildDrawable();
            if (childDrawable != null) {
                renderWindowDrawable(childDrawable.drawable, x + childDrawable.x, y + childDrawable.y, transparent, fullscreenTransformation);
            }
        }
    }

    private void renderWindows() {
        windowMaterial.use();
        windowMaterial.setUniformVec2(windowMaterial.uniforms.viewSize, xServer.screenInfo.width, xServer.screenInfo.height);
        quadVertices.bind(windowMaterial.programId);

        try (XLock lock = xServer.lock(XServer.Lockable.DRAWABLE_MANAGER)) {
            for (RenderableWindow window : renderableWindows) {
                if (!window.content.isOffscreenStorage()) {
                    renderWindowDrawable(window.content, window.rootX, window.rootY, window.transparent, window.fullscreenTransformation);
                }
            }
        }

        quadVertices.disable();
    }

    private void renderCursor() {
        cursorMaterial.use();
        cursorMaterial.setUniformVec2(cursorMaterial.uniforms.viewSize, xServer.screenInfo.width, xServer.screenInfo.height);
        quadVertices.bind(cursorMaterial.programId);

        try (XLock lock = xServer.lock(XServer.Lockable.DRAWABLE_MANAGER)) {
            Window pointWindow = xServer.inputDeviceManager.getPointWindow();
            Cursor cursor = pointWindow != null ? pointWindow.attributes.getCursor() : null;
            short x = xServer.pointer.getClampedX();
            short y = xServer.pointer.getClampedY();

            if (cursor != null) {
                if (cursor.isVisible()) renderCursorDrawable(cursor.cursorImage, x - cursor.hotSpotX, y - cursor.hotSpotY);
            }
            else renderCursorDrawable(rootCursorDrawable, x - rootCursorHotspotX, y - rootCursorHotspotY);
        }

        quadVertices.disable();
    }

    public void toggleFullscreen() {
        toggleFullscreen = true;
        xServerView.requestRender();
    }

    private Drawable createRootCursorDrawable() {
        Context context = xServerView.getContext();
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        Bitmap bitmap = BitmapFactory.decodeResource(context.getResources(), R.drawable.cursor, options);
        if (bitmap != null) {
            // 配套资源记录默认箭头尖位置；协议光标继续使用各自的 hotSpotX/hotSpotY。
            rootCursorHotspotX = clampHotspot(
                    context.getResources().getInteger(R.integer.cursor_hotspot_x), bitmap.getWidth());
            rootCursorHotspotY = clampHotspot(
                    context.getResources().getInteger(R.integer.cursor_hotspot_y), bitmap.getHeight());
        }
        return Drawable.fromBitmap(bitmap);
    }

    private static int clampHotspot(int hotspot, int size) {
        return Math.max(0, Math.min(hotspot, Math.max(0, size - 1)));
    }

    private void updateScene() {
        try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER, XServer.Lockable.DRAWABLE_MANAGER)) {
            renderableWindows.clear();
            collectRenderableWindows(xServer.windowManager.rootWindow, xServer.windowManager.rootWindow.getX(), xServer.windowManager.rootWindow.getY());
        }
    }

    private void collectRenderableWindows(Window window, int x, int y) {
        if (!window.isRenderable()) return;
        if (window != xServer.windowManager.rootWindow && window.attributes.isViewable() && isWindowVisibleInCurrentMode(window)) {
            Window parent = window.getParent();
            boolean transparent = window.attributes.isTransparent() || parent.attributes.isTransparent() || parent.isLayered() || window.isLayered();

            if (forceWindowsFullscreen) {
                short width = window.getWidth();
                short height = window.getHeight();
                FullscreenTransformation fullscreenTransformation = null;

                boolean inBounds = width >= ScreenInfo.MIN_WIDTH && height >= ScreenInfo.MIN_HEIGHT && width < xServer.screenInfo.width && height < xServer.screenInfo.height;
                if (window.getType() == Window.Type.NORMAL && inBounds && window.hasNoDecorations()) {
                    fullscreenTransformation = window.getFullscreenTransformation();
                    if (fullscreenTransformation == null) window.setFullscreenTransformation(fullscreenTransformation = new FullscreenTransformation(window));
                    fullscreenTransformation.update(xServer.screenInfo, window.getWidth(), window.getHeight());

                    if (parent != xServer.windowManager.rootWindow && parent.getChildCount() == 1 && parent.hasDecoration(Decoration.BORDER) && parent.hasDecoration(Decoration.TITLE)) {
                        FullscreenTransformation parentFullscreenTransformation = parent.getFullscreenTransformation();
                        if (parentFullscreenTransformation == null) parent.setFullscreenTransformation(parentFullscreenTransformation = new FullscreenTransformation(parent));
                        parentFullscreenTransformation.update(xServer.screenInfo, parent.getWidth(), parent.getHeight());

                        removeRenderableWindow(parent);
                    }
                    else parent.setFullscreenTransformation(null);
                }
                else window.setFullscreenTransformation(null);

                renderableWindows.add(new RenderableWindow(window.getContent(), x, y, transparent, fullscreenTransformation));
            }
            else renderableWindows.add(new RenderableWindow(window.getContent(), x, y, transparent, null));
        }

        for (Window child : window.getChildren()) {
            collectRenderableWindows(child, child.getX() + x, child.getY() + y);
        }
    }

    private void removeRenderableWindow(Window window) {
        for (int i = 0; i < renderableWindows.size(); i++) {
            if (renderableWindows.get(i).content == window.getContent()) {
                renderableWindows.remove(i);
                break;
            }
        }
    }

    private void updateWindowPosition(Window window) {
        for (RenderableWindow renderableWindow : renderableWindows) {
            if (renderableWindow.content == window.getContent()) {
                renderableWindow.rootX = window.getRootX();
                renderableWindow.rootY = window.getRootY();
                break;
            }
        }
    }

    public void setCursorVisible(boolean cursorVisible) {
        this.cursorVisible = cursorVisible;
        xServerView.requestRender();
    }

    public boolean isCursorVisible() {
        return cursorVisible;
    }

    public float getCursorScale() {
        return cursorScale;
    }

    public void setCursorScale(float cursorScale) {
        this.cursorScale = cursorScale;
    }

    public int getCursorColor() {
        return cursorBackColor;
    }

    public void setCursorColor(int cursorColor) {
        this.cursorBackColor = cursorColor;
        this.cursorForeColor = ColorUtils.calculateLuminance(cursorColor) < 0.5f ? 0xffffff : 0x000000;
    }

    public boolean isScreenOffsetYRelativeToCursor() {
        return screenOffsetYRelativeToCursor;
    }

    public void setScreenOffsetYRelativeToCursor(boolean screenOffsetYRelativeToCursor) {
        this.screenOffsetYRelativeToCursor = screenOffsetYRelativeToCursor;
        xServerView.requestRender();
    }

    public boolean isForceWindowsFullscreen() {
        return forceWindowsFullscreen;
    }

    public void setForceWindowsFullscreen(boolean forceWindowsFullscreen) {
        this.forceWindowsFullscreen = forceWindowsFullscreen;
    }

    public boolean isFullscreen() {
        return fullscreen;
    }

    public float getMagnifierZoom() {
        return magnifierZoom;
    }

    public void setMagnifierZoom(float magnifierZoom) {
        this.magnifierZoom = magnifierZoom;
        xServerView.requestRender();
    }

    public int[] getPixelsARGB(int x, int y, int width, int height, boolean flipY) {
        ByteBuffer pixelBuffer = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder());
        GLES20.glReadPixels(x, y, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixelBuffer);

        IntBuffer colors = pixelBuffer.asIntBuffer();
        int[] result = new int[width * height];
        if (flipY) {
            for (int i = 0; i < height; i++) {
                colors.position((height - i - 1) * width);
                colors.get(result, i * width, width);
            }
        }
        else colors.get(result);

        for (int i = 0; i < result.length; i++) {
            result[i] = ((result[i] & 0xff00ff00)) | ((result[i] & 0x000000ff) << 16) | ((result[i] & 0x00ff0000) >> 16);
        }
        return result;
    }

    public void takeWindowScreenshot(final Drawable drawable, final Callback<Bitmap> callback) {
        xServerView.queueEvent(() -> {
            synchronized (drawable.renderLock) {
                Texture texture = drawable.getTexture();
                texture.updateFromDrawable();

                int[] framebufferSize = ImageUtils.getScaledSize(drawable.width, drawable.height, 0, 256);

                RenderTarget renderTarget = new RenderTarget();
                renderTarget.allocateFramebuffer(framebufferSize[0], framebufferSize[1]);

                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, renderTarget.getFramebuffer());
                GLES20.glViewport(0, 0, framebufferSize[0], framebufferSize[1]);
                viewportNeedsUpdate = true;
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

                ScreenMaterial material = new ScreenMaterial();
                material.use();
                material.setUniformBool(material.uniforms.flipY, texture.isFlipY());
                quadVertices.bind(material.programId);

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.getTextureId());
                material.setUniformInt(material.uniforms.screenTexture, 0);
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, quadVertices.count());
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
                quadVertices.disable();

                int[] colors = getPixelsARGB(0, 0, framebufferSize[0], framebufferSize[1], false);
                Bitmap bitmap = Bitmap.createBitmap(colors, framebufferSize[0], framebufferSize[1], Bitmap.Config.ARGB_8888);

                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
                renderTarget.destroy();
                material.destroy();

                callback.call(bitmap);
            }
        });
        xServerView.requestRender();
    }
}
