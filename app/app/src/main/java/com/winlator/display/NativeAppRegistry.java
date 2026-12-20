package com.winlator.display;

import android.view.View;

import com.winlator.XServerDisplayActivity;
import com.winlator.container.Container;
import com.winlator.winhandler.WinHandler;

import java.util.LinkedHashMap;

/** 系统应用原生页面注册表，集中管理可用页面并提供是否可用的查询。 */
public abstract class NativeAppRegistry {
    public static final String PAGE_CONTAINER_FILES = "container_files";
    public static final String PAGE_CONTAINER_INFO = "container_info";

    private static final LinkedHashMap<String, NativeAppPage> PAGES = new LinkedHashMap<>();

    static {
        register(new ContainerFilesPage());
        register(new ContainerInfoPage());
    }

    public static synchronized void register(NativeAppPage page) {
        if (page == null || page.getId() == null || page.getId().isEmpty()) return;
        PAGES.put(page.getId(), page);
    }

    public static synchronized boolean isAvailable(String pageId) {
        return pageId != null && PAGES.containsKey(pageId);
    }

    public static synchronized View createView(String pageId, XServerDisplayActivity activity, Container container, WinHandler winHandler) {
        NativeAppPage page = pageId != null ? PAGES.get(pageId) : null;
        if (page == null) return null;
        return page.createView(activity, container, winHandler);
    }

    public static synchronized void releaseView(String pageId, View view) {
        NativeAppPage page = pageId != null ? PAGES.get(pageId) : null;
        if (page != null && view != null) page.release(view);
    }
}