package com.winlator.display;

import android.view.View;

import com.winlator.XServerDisplayActivity;
import com.winlator.container.Container;
import com.winlator.winhandler.WinHandler;

/**
 * 系统应用的原生页面接口：页面直接运行在 Android 侧，读取容器的文件、进程与配置，
 * 不经过 Wine 窗口；未注册或创建失败时由上层回退为 Wine 窗口呈现。
 */
public interface NativeAppPage {
    String getId();

    View createView(XServerDisplayActivity activity, Container container, WinHandler winHandler);

    default void release(View view) {}
}