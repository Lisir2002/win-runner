package com.winlator;

import android.app.Application;

import com.winlator.core.LogManager;

/**
 * 应用入口：在进程启动时初始化统一日志管理器，
 * 安装未捕获异常处理器并读取系统历史退出原因。
 */
public class WinRunnerApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        LogManager.init(this);
    }
}
